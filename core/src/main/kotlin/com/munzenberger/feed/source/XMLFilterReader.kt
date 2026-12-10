package com.munzenberger.feed.source

import java.io.FilterReader
import java.io.InputStream
import java.io.InputStreamReader
import java.io.Reader
import java.util.Objects

class XMLFilterReader internal constructor(
    reader: Reader,
    private val encoding: String,
) : FilterReader(reader) {
    constructor(inStream: InputStream, encoding: String) : this(InputStreamReader(inStream, encoding), encoding)

    companion object {
        private const val BYTE_ORDER_MARK = '\uFEFF'
        private const val BUFFER_SIZE = 8192
    }

    private val buffer = CharArray(BUFFER_SIZE)
    private var bufferPosition = 0
    private var bufferLength = 0

    private var firstChar: Boolean = true
    private var contentStarted: Boolean = false

    // a high surrogate waiting to see if the next char is its matching low surrogate
    private var pendingHighSurrogate: Char? = null

    // an accepted char that did not fit in the caller's buffer, emitted first on the next read
    private var carry: Char? = null

    override fun read(): Int = throw UnsupportedOperationException()

    override fun reset(): Unit = throw UnsupportedOperationException()

    override fun markSupported(): Boolean = false

    override fun mark(readAheadLimit: Int): Unit = throw UnsupportedOperationException()

    override fun ready(): Boolean = carry != null || bufferPosition < bufferLength || super.ready()

    override fun skip(n: Long): Long {
        require(n >= 0) { "skip value is negative" }
        val skipBuffer = CharArray(minOf(n, BUFFER_SIZE.toLong()).toInt())
        var remaining = n
        while (remaining > 0) {
            val read = read(skipBuffer, 0, minOf(remaining, skipBuffer.size.toLong()).toInt())
            if (read < 0) break
            remaining -= read
        }
        return n - remaining
    }

    override fun read(
        cbuf: CharArray,
        off: Int,
        len: Int,
    ): Int {
        Objects.checkFromIndexSize(off, len, cbuf.size)
        if (len == 0) {
            return 0
        }

        val end = off + len
        var pointer = off

        fun emit(c: Char) {
            if (pointer < end) {
                cbuf[pointer++] = c
            } else {
                carry = c
            }
        }

        carry?.let {
            cbuf[pointer++] = it
            carry = null
        }

        while (pointer < end && hasBufferedInput(canBlock = pointer == off)) {
            process(buffer[bufferPosition++]) { emit(it) }
        }

        return if (pointer == off) -1 else pointer - off
    }

    /**
     * Returns true if the internal buffer has chars to process, refilling it from the underlying
     * reader only when [canBlock] is true (i.e. there is nothing yet to return to the caller).
     */
    private fun hasBufferedInput(canBlock: Boolean): Boolean =
        bufferPosition < bufferLength || (canBlock && fillBuffer())

    private inline fun process(
        c: Char,
        emit: (Char) -> Unit,
    ) {
        if (firstChar) {
            firstChar = false
            // strip the UTF-8 byte order mark, if present
            if (encoding == "UTF-8" && c == BYTE_ORDER_MARK) {
                return
            }
        }

        if (!contentStarted) {
            // trim any leading whitespace
            if (c.isWhitespace()) {
                return
            }
            contentStarted = true
        }

        // any pending high surrogate not completed by this char is unpaired and dropped
        val high = pendingHighSurrogate
        pendingHighSurrogate = null

        when {
            c.isHighSurrogate() -> pendingHighSurrogate = c
            // a correctly paired surrogate is a valid supplementary character; a lone low surrogate is dropped
            c.isLowSurrogate() -> if (high != null) {
                emit(high)
                emit(c)
            }
            c.isValidXML() -> emit(c)
        }
    }

    /**
     * Refills the internal buffer from the underlying reader.
     * Returns false at end of stream, dropping any unpaired high surrogate.
     */
    private fun fillBuffer(): Boolean {
        var read: Int
        do {
            read = super.read(buffer, 0, buffer.size)
        } while (read == 0)

        if (read < 0) {
            pendingHighSurrogate = null
            return false
        }

        bufferPosition = 0
        bufferLength = read
        return true
    }
}

// Supplementary characters (0x10000..0x10FFFF) are handled as surrogate pairs in XMLFilterReader.read.
private fun Char.isValidXML(): Boolean =
    code.let {
        // https://www.w3.org/TR/xml/#charsets
        it == 0x9 ||
            it == 0xA ||
            it == 0xD ||
            it in 0x20..0xD7FF ||
            it in 0xE000..0xFFFD
    }
