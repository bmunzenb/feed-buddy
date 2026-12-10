package com.munzenberger.feed.client

import java.io.IOException
import java.net.URI
import java.net.URISyntaxException
import java.net.URL

/**
 * Resolves a redirect `Location` header against the URL of the request that produced it,
 * following RFC 3986 reference resolution.
 */
class LocationResolver(
    private val url: URL,
) {
    private companion object {
        val allowedSchemes = setOf("http", "https")
    }

    /**
     * @return the absolute, normalized URI of [location], or `null` if [location] is `null`
     * @throws IOException if [location] is not a valid URI reference, or does not resolve to an
     * http or https URI
     */
    fun resolve(location: String?): URI? {
        if (location == null) {
            return null
        }

        val resolved = resolveReference(location)

        // never let a server redirect to a local or non-web resource (e.g. file:, jar:, ftp:)
        val scheme = resolved.scheme?.lowercase()
        if (scheme !in allowedSchemes) {
            throw IOException("Unsupported redirect scheme '$scheme' in 'Location' header: $location")
        }

        return resolved
    }

    private fun resolveReference(location: String): URI {
        val reference = location.trim()
        return try {
            val base = url.toURI()
            if (reference.startsWith("?")) {
                // java.net.URI follows RFC 2396 here and drops the last path segment;
                // RFC 3986 keeps the base path and replaces only the query
                val basePath = base.toString().substringBefore('#').substringBefore('?')
                URI(basePath + reference).normalize()
            } else {
                base.resolve(reference).normalize()
            }
        } catch (e: IllegalArgumentException) {
            throw IOException("Invalid redirect 'Location' header: $location", e)
        } catch (e: URISyntaxException) {
            throw IOException("Invalid redirect 'Location' header: $location", e)
        }
    }
}
