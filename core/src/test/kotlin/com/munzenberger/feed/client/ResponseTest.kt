package com.munzenberger.feed.client

import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

class ResponseTest {
    private val url = URI("http://example.com/feed.xml").toURL()

    private class TrackingInputStream(
        private val failOnClose: Boolean = false,
    ) : InputStream() {
        private val delegate = ByteArrayInputStream(ByteArray(0))
        var closed = false

        override fun read(): Int = delegate.read()

        override fun close() {
            closed = true
            if (failOnClose) throw IOException("close failed")
        }
    }

    private class TrackingHttpURLConnection(
        url: URL,
    ) : HttpURLConnection(url) {
        var disconnected = false

        override fun disconnect() {
            disconnected = true
        }

        override fun usingProxy(): Boolean = false

        override fun connect() = Unit
    }

    private fun response(
        inStream: InputStream,
        connection: TrackingHttpURLConnection,
    ) = Response(
        resolvedUrl = url,
        contentType = ContentType(null),
        contentDisposition = ContentDisposition(null),
        inStream = inStream,
        connection = connection,
    )

    @Test
    fun `close closes the stream and disconnects the connection`() {
        val inStream = TrackingInputStream()
        val connection = TrackingHttpURLConnection(url)

        response(inStream, connection).close()

        assertTrue(inStream.closed)
        assertTrue(connection.disconnected)
    }

    @Test
    fun `close disconnects the connection even if closing the stream fails`() {
        val inStream = TrackingInputStream(failOnClose = true)
        val connection = TrackingHttpURLConnection(url)

        assertThrows(IOException::class.java) { response(inStream, connection).close() }

        assertTrue(inStream.closed)
        assertTrue(connection.disconnected)
    }
}
