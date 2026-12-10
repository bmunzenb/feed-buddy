package com.munzenberger.feed.handler

import com.munzenberger.feed.Item
import com.munzenberger.feed.client.ContentDisposition
import com.munzenberger.feed.client.ContentType
import com.munzenberger.feed.client.Response
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.nio.file.Files
import java.time.Instant

class DownloadEnclosuresTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `it extracts a file for a simple source URL`() {
        val filename = URI("http://www.example.com/foo/bar/file.ext").toURL().filename

        assertEquals("file.ext", filename)
    }

    @Test
    fun `it extracts a file for a source URL with parameters`() {
        val filename = URI("http://www.example.com/foo/bar/file.ext?abc=123").toURL().filename

        assertEquals("file.ext", filename)
    }

    @Test
    fun `it extracts a file for a source URL with encoded characters`() {
        val filename = URI("http://www.example.com/foo/bar/fizz+-%20buzz.ext").toURL().filename

        assertEquals("fizz - buzz.ext", filename)
    }

    @Test
    fun `it maps to a unique local file for a duplicate file name`() {
        val handler = DownloadEnclosures().apply { targetDirectory = tempFolder.root.path }
        val filename = "duplicate.ext"

        val localFile = handler.targetFileFor(filename)
        Files.createFile(localFile)

        val dupFile = handler.targetFileFor(filename)

        assertNotEquals(localFile, dupFile)
    }

    @Test
    fun `it rejects a filename that traverses to the parent directory`() {
        val handler = DownloadEnclosures()

        assertThrows(IOException::class.java) {
            handler.targetFileFor("..")
        }
    }

    @Test
    fun `it rejects a filename that is the current directory`() {
        val handler = DownloadEnclosures()

        assertThrows(IOException::class.java) {
            handler.targetFileFor(".")
        }
    }

    @Test
    fun `it maps to a local file for encoded invalid characters`() {
        val localFile =
            URI(
                "https://anchor.fm/s/10bb8090/podcast/play/10052621/https%3A%2F%2Fd3ctxlq1ktw2nl.cloudfront.net%2Fproduction%2F2020-0-30%2F45841909-22050-1-24041a3ac9d8e.mp3",
            ).toURL().filename

        assertEquals("45841909-22050-1-24041a3ac9d8e.mp3", localFile)
    }

    @Test
    fun `it returns the url unchanged when there are no parameters`() {
        val uri = "http://www.example.com/foo/bar/file.ext".withQueryParameters(emptyMap())

        assertEquals(URI("http://www.example.com/foo/bar/file.ext"), uri)
    }

    @Test
    fun `it appends parameters as a new query string`() {
        val uri = "http://www.example.com/foo/bar/file.ext".withQueryParameters(mapOf("token" to "abc123"))

        assertEquals(URI("http://www.example.com/foo/bar/file.ext?token=abc123"), uri)
    }

    @Test
    fun `it merges parameters into an existing query string`() {
        val uri = "http://www.example.com/foo/bar/file.ext?abc=123".withQueryParameters(mapOf("token" to "abc123"))

        assertEquals(URI("http://www.example.com/foo/bar/file.ext?abc=123&token=abc123"), uri)
    }

    @Test
    fun `it percent encodes parameter names and values`() {
        val uri = "http://www.example.com/foo/bar/file.ext".withQueryParameters(mapOf("a key" to "a&value"))

        assertEquals(URI("http://www.example.com/foo/bar/file.ext?a+key=a%26value"), uri)
    }

    @Test
    fun `it encodes spaces in a url without parameters`() {
        val uri = "http://www.example.com/foo/my episode.mp3".withQueryParameters(emptyMap())

        assertEquals(URI("http://www.example.com/foo/my%20episode.mp3"), uri)
    }

    @Test
    fun `it encodes spaces in a url with parameters`() {
        val uri = "http://www.example.com/foo/my episode.mp3?a=b c".withQueryParameters(mapOf("token" to "abc123"))

        assertEquals(URI("http://www.example.com/foo/my%20episode.mp3?a=b%20c&token=abc123"), uri)
    }

    @Test
    fun `it does not double encode an encoded url`() {
        val uri = "http://www.example.com/foo/my%20episode.mp3?a=b%26c".toLenientURI()

        assertEquals(URI("http://www.example.com/foo/my%20episode.mp3?a=b%26c"), uri)
    }

    @Test
    fun `it encodes only the unencoded characters of a partially encoded url`() {
        val uri = "http://www.example.com/foo/a%20b c.mp3".toLenientURI()

        assertEquals(URI("http://www.example.com/foo/a%20b%20c.mp3"), uri)
    }

    @Test
    fun `it encodes a percent sign that is not an escape`() {
        val uri = "http://www.example.com/foo/100% pure.mp3".toLenientURI()

        assertEquals(URI("http://www.example.com/foo/100%25%20pure.mp3"), uri)
    }

    @Test
    fun `it encodes non-ASCII characters as UTF-8`() {
        val uri = "http://www.example.com/foo/café 😀.mp3".toLenientURI()

        assertEquals(URI("http://www.example.com/foo/caf%C3%A9%20%F0%9F%98%80.mp3"), uri)
    }

    @Test
    fun `it keeps brackets in an IPv6 host`() {
        val uri = "http://[::1]:8080/foo/[1].mp3".toLenientURI()

        assertEquals(URI("http://[::1]:8080/foo/%5B1%5D.mp3"), uri)
        assertEquals("[::1]", uri.host)
    }

    @Test
    fun `it derives the decoded filename from an encoded url`() {
        val url = "http://www.example.com/foo/my episode.mp3".toLenientURI().toURL()

        assertEquals("my episode.mp3", url.filename)
    }

    @Test
    fun `it closes the response when the target file cannot be resolved`() {
        var closed = false
        val inStream =
            object : ByteArrayInputStream(ByteArray(0)) {
                override fun close() {
                    closed = true
                }
            }

        // a URL ending in '/' yields an empty filename, which resolves to the target directory itself
        val url = URI("http://www.example.com/foo/").toURL()

        val response =
            Response(
                resolvedUrl = url,
                contentType = ContentType(null),
                contentDisposition = ContentDisposition(null),
                inStream = inStream,
                connection = url.openConnection(),
            )

        val item =
            Item(
                title = "title",
                content = "content",
                link = "link",
                guid = "guid",
                timestamp = "",
                enclosures = emptyList(),
                categories = emptyList(),
            )

        assertThrows(IOException::class.java) {
            DownloadEnclosures().downloadResponse(response, item) {}
        }

        assertTrue(closed)
    }

    @Test
    fun `it moves a successful download to the target file`() {
        val handler = DownloadEnclosures().apply { targetDirectory = tempFolder.root.path }
        val timestamp = Instant.parse("2020-01-02T03:04:05Z")

        handler.executeForResponses(
            listOf { response("file.ext", ByteArrayInputStream("hello".toByteArray())) },
            item(timestamp.toString()),
        ) {}

        val target = tempFolder.root.toPath().resolve("file.ext")
        assertEquals(listOf("file.ext"), directoryContents())
        assertEquals("hello", Files.readString(target))
        assertEquals(timestamp.toEpochMilli(), Files.getLastModifiedTime(target).toMillis())
    }

    @Test
    fun `it leaves no files behind when a download fails`() {
        val handler = DownloadEnclosures().apply { targetDirectory = tempFolder.root.path }
        val inStream = FailingInputStream()

        assertThrows(IOException::class.java) {
            handler.executeForResponses(listOf { response("file.ext", inStream) }, item()) {}
        }

        assertEquals(emptyList<String>(), directoryContents())
        assertTrue(inStream.closed)
    }

    @Test
    fun `it saves to the original filename when retried after a failure`() {
        val handler = DownloadEnclosures().apply { targetDirectory = tempFolder.root.path }

        assertThrows(IOException::class.java) {
            handler.executeForResponses(listOf { response("file.ext", FailingInputStream()) }, item()) {}
        }

        handler.executeForResponses(
            listOf { response("file.ext", ByteArrayInputStream("hello".toByteArray())) },
            item(),
        ) {}

        assertEquals(listOf("file.ext"), directoryContents())
    }

    @Test
    fun `it saves no enclosures when a later enclosure fails`() {
        val handler = DownloadEnclosures().apply { targetDirectory = tempFolder.root.path }
        var thirdRequested = false

        assertThrows(IOException::class.java) {
            handler.executeForResponses(
                listOf(
                    { response("first.ext", ByteArrayInputStream("first".toByteArray())) },
                    { response("second.ext", FailingInputStream()) },
                    {
                        thirdRequested = true
                        response("third.ext", ByteArrayInputStream("third".toByteArray()))
                    },
                ),
                item(),
            ) {}
        }

        assertEquals(emptyList<String>(), directoryContents())
        assertFalse(thirdRequested)
    }

    @Test
    fun `it saves enclosures with the same filename to unique files`() {
        val handler = DownloadEnclosures().apply { targetDirectory = tempFolder.root.path }

        handler.executeForResponses(
            listOf(
                { response("file.ext", ByteArrayInputStream("first".toByteArray())) },
                { response("file.ext", ByteArrayInputStream("second".toByteArray())) },
            ),
            item(),
        ) {}

        val files = directoryContents()
        assertEquals(2, files.size)
        assertEquals("first", Files.readString(tempFolder.root.toPath().resolve("file.ext")))
        assertEquals(
            "second",
            Files.readString(tempFolder.root.toPath().resolve(files.single { it != "file.ext" })),
        )
    }

    private fun directoryContents(): List<String> =
        Files.list(tempFolder.root.toPath()).use { files ->
            files.map { it.fileName.toString() }.sorted().toList()
        }

    private fun response(
        filename: String,
        inStream: InputStream,
    ): Response {
        val url = URI("http://www.example.com/$filename").toURL()

        return Response(
            resolvedUrl = url,
            contentType = ContentType(null),
            contentDisposition = ContentDisposition(null),
            inStream = inStream,
            connection = url.openConnection(),
        )
    }

    private fun item(timestamp: String = "") =
        Item(
            title = "title",
            content = "content",
            link = "link",
            guid = "guid",
            timestamp = timestamp,
            enclosures = emptyList(),
            categories = emptyList(),
        )

    // returns some bytes, then fails as a dropped connection would
    private class FailingInputStream : InputStream() {
        private var remaining = 1024
        var closed = false

        override fun read(): Int = if (remaining-- > 0) 'x'.code else throw IOException("Connection reset")

        override fun close() {
            closed = true
        }
    }
}
