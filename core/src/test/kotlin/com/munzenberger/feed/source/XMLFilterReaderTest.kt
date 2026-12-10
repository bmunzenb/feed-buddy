package com.munzenberger.feed.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.StringReader
import java.nio.charset.Charset

class XMLFilterReaderTest {
    private val emoji = "\uD83D\uDE00" // 😀 U+1F600

    private fun utf8Reader(text: String) =
        XMLFilterReader(ByteArrayInputStream(text.toByteArray(Charsets.UTF_8)), "UTF-8")

    // JDK charset decoders replace unpaired surrogates with U+FFFD, so feed the chars in
    // directly to exercise the filter's own unpaired surrogate handling.
    private fun charReader(text: String) = XMLFilterReader(StringReader(text), "UTF-8")

    private fun XMLFilterReader.readAll(chunkSize: Int = 1024): String {
        val result = StringBuilder()
        val buffer = CharArray(chunkSize)
        while (true) {
            val read = read(buffer, 0, chunkSize)
            if (read < 0) break
            assertNotEquals("read must not return 0 for a non-empty buffer", 0, read)
            result.appendRange(buffer, 0, read)
        }
        return result.toString()
    }

    @Test
    fun `it keeps emoji`() {
        val text = "<title>Hello $emoji world</title>"
        assertEquals(text, utf8Reader(text).readAll())
    }

    @Test
    fun `it keeps emoji split across reads`() {
        val text = "<a>$emoji$emoji x$emoji</a>"
        for (chunkSize in 1..7) {
            assertEquals("chunk size $chunkSize", text, utf8Reader(text).readAll(chunkSize))
        }
    }

    @Test
    fun `it keeps emoji split across underlying reads`() {
        // place a surrogate pair across the internal 8192 char buffer boundary
        val text = "<a>" + "x".repeat(8192 - 4) + emoji + "</a>"
        assertEquals(text, utf8Reader(text).readAll(1000))
    }

    @Test
    fun `it drops unpaired high surrogate followed by a regular char`() {
        assertEquals("<a>bc</a>", charReader("<a>b\uD83Dc</a>").readAll())
    }

    @Test
    fun `it drops unpaired high surrogate followed by another high surrogate`() {
        assertEquals("<a>$emoji</a>", charReader("<a>\uD83D$emoji</a>").readAll())
    }

    @Test
    fun `it drops lone low surrogate`() {
        assertEquals("<a>bc</a>", charReader("<a>b\uDE00c</a>").readAll())
    }

    @Test
    fun `it drops unpaired high surrogate at end of stream`() {
        assertEquals("<a/>", charReader("<a/>\uD83D").readAll())
    }

    @Test
    fun `it strips the UTF-8 byte order mark`() {
        assertEquals("<a/>", utf8Reader("\uFEFF<a/>").readAll())
    }

    @Test
    fun `it trims leading whitespace`() {
        assertEquals("<a> b </a>", utf8Reader(" \n\t <a> b </a>").readAll())
    }

    @Test
    fun `it removes invalid control characters`() {
        assertEquals("<a>bc\td</a>", utf8Reader("<a>b\u0001c\td\u001F</a>").readAll())
    }

    @Test
    fun `it does not return 0 when a chunk is entirely filtered`() {
        val text = " ".repeat(10) + "\u0001".repeat(10) + "<a/>"
        assertEquals("<a/>", utf8Reader(text).readAll(5))
    }

    @Test
    fun `it returns -1 for empty input`() {
        assertEquals(-1, utf8Reader("").read(CharArray(10), 0, 10))
        assertEquals(-1, utf8Reader("   ").read(CharArray(10), 0, 10))
    }

    @Test
    fun `it skips characters`() {
        val reader = utf8Reader("<a>$emoji</a>")
        assertEquals(3L, reader.skip(3))
        assertEquals("$emoji</a>", reader.readAll())
    }

    @Test
    fun `it decodes with the given charset`() {
        val text = "<a>$emoji</a>"
        val reader = XMLFilterReader(ByteArrayInputStream(text.toByteArray(Charset.forName("UTF-16"))), "UTF-16")
        assertEquals(text, reader.readAll())
    }
}
