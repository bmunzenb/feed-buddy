package com.munzenberger.feed.client

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.zip.GZIPInputStream
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.DurationUnit

object URLClientDefaults {
    var userAgent: String = "Feed-Buddy/SNAPSHOT (+https://github.com/bmunzenb/feed-buddy)"
    var timeout: Duration = 30.seconds
    var maxRedirects: Int = 20
}

class URLClient(
    private val userAgent: String = URLClientDefaults.userAgent,
    private val timeout: Duration = URLClientDefaults.timeout,
    private val maxRedirects: Int = URLClientDefaults.maxRedirects,
) {
    companion object {
        private val redirectCodes =
            setOf(
                HttpURLConnection.HTTP_MOVED_PERM,
                HttpURLConnection.HTTP_MOVED_TEMP,
                HttpURLConnection.HTTP_SEE_OTHER,
                307, // Temporary Redirect (since HTTP/1.1)
                308, // Permanent Redirect (RFC 7538)
            )
    }

    /**
     * @param accept the value of the `Accept` request header, sent on every request including redirects
     */
    fun connect(
        url: URL,
        accept: String = "application/xml",
    ): Response =
        connect(
            url = url,
            requestProperties =
                mapOf(
                    "User-agent" to userAgent,
                    "Accept" to accept,
                ),
            locations = emptySet(),
        )

    private fun connect(
        url: URL,
        requestProperties: Map<String, String>,
        locations: Set<URI>,
    ): Response {
        val connection =
            url.openConnection().apply {
                connectTimeout = timeout.toInt(DurationUnit.MILLISECONDS)
                readTimeout = timeout.toInt(DurationUnit.MILLISECONDS)
            }

        requestProperties.forEach(connection::setRequestProperty)

        if (connection is HttpURLConnection) {
            // HttpURLConnection will not follow redirects if the protocol changes (e.g. HTTP -> HTTPS)
            // so we need to manually handle redirects
            connection.instanceFollowRedirects = false

            val responseCode = connection.responseCode

            // handle redirects
            if (responseCode in redirectCodes) {
                val redirectLocation = redirectLocation(url, connection, locations)
                return connect(redirectLocation.toURL(), requestProperties, locations + redirectLocation)
            }
        }

        val rawStream = connection.getInputStream()

        // handle gzip encoded responses
        val inStream =
            try {
                if (connection.contentEncoding.equals("gzip", true)) GZIPInputStream(rawStream) else rawStream
            } catch (e: IOException) {
                rawStream.close()
                (connection as? HttpURLConnection)?.disconnect()
                throw e
            }

        return Response(
            resolvedUrl = url,
            contentType = ContentType(connection.contentType),
            contentDisposition = ContentDisposition(connection.getHeaderField("Content-Disposition")),
            inStream = inStream,
            connection = connection,
        )
    }

    /**
     * Resolves the next location to request for a redirect response, always disconnecting [connection].
     */
    private fun redirectLocation(
        url: URL,
        connection: HttpURLConnection,
        locations: Set<URI>,
    ): URI =
        try {
            val location =
                LocationResolver(url).resolve(connection.getHeaderField("Location"))
                    ?: throw IOException(
                        "Redirect response ${connection.responseCode} with no 'Location' in header: " +
                            "${connection.headerFields}",
                    )

            when {
                locations.contains(location) -> {
                    throw IOException("Infinite redirect detected: $location -> $locations")
                }

                locations.size >= maxRedirects -> {
                    throw IOException("Server redirected too many times: ${locations.size}")
                }

                else -> {
                    location
                }
            }
        } finally {
            connection.disconnect()
        }
}
