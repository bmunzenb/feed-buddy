package com.munzenberger.feed.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException
import java.net.URI

class LocationResolverTest {
    private fun resolve(
        base: String,
        location: String?,
    ): String? = LocationResolver(URI(base).toURL()).resolve(location)?.toString()

    @Test
    fun `location resolver handles null location`() {
        assertNull(resolve("https://test.com", null))
    }

    @Test
    fun `location resolver handles fully qualified url location`() {
        assertEquals(
            "https://fullyqualified.com",
            resolve("https://test.com", "https://fullyqualified.com"),
        )
    }

    @Test
    fun `location resolver handles absolute path location`() {
        assertEquals(
            "https://test.com/alternate/path",
            resolve("https://test.com/path/to/resource", "/alternate/path"),
        )
    }

    @Test
    fun `location resolver handles relative path location`() {
        assertEquals(
            "https://test.com/path/to/alternate/resource",
            resolve("https://test.com/path/to/resource", "alternate/resource"),
        )
    }

    @Test
    fun `location resolver handles relative path with naked domain`() {
        assertEquals(
            "https://test.com/alternate/resource",
            resolve("https://test.com", "alternate/resource"),
        )
    }

    @Test
    fun `location resolver handles protocol-relative location`() {
        assertEquals(
            "https://cdn.example.com/feed.xml",
            resolve("https://test.com/path/to/resource", "//cdn.example.com/feed.xml"),
        )
    }

    @Test
    fun `location resolver handles parent directory location`() {
        assertEquals(
            "https://test.com/path/other/feed.xml",
            resolve("https://test.com/path/to/resource", "../other/feed.xml"),
        )
    }

    @Test
    fun `location resolver handles current directory location`() {
        assertEquals(
            "https://test.com/path/to/feed.xml",
            resolve("https://test.com/path/to/resource", "./feed.xml"),
        )
    }

    @Test
    fun `location resolver normalizes dot segments in absolute path`() {
        assertEquals(
            "https://test.com/b",
            resolve("https://test.com/path/to/resource", "/a/../b"),
        )
    }

    @Test
    fun `location resolver handles query-only location`() {
        assertEquals(
            "https://test.com/path/to/resource?page=2",
            resolve("https://test.com/path/to/resource?page=1", "?page=2"),
        )
    }

    @Test
    fun `location resolver handles uppercase scheme as absolute`() {
        assertEquals(
            "HTTPS://Other.com/y",
            resolve("http://test.com/x", "HTTPS://Other.com/y"),
        )
    }

    @Test
    fun `location resolver trims whitespace`() {
        assertEquals(
            "https://other.com/feed.xml",
            resolve("https://test.com", " https://other.com/feed.xml "),
        )
    }

    @Test
    fun `location resolver allows http to https redirect`() {
        assertEquals(
            "https://test.com/feed.xml",
            resolve("http://test.com/feed.xml", "https://test.com/feed.xml"),
        )
    }

    @Test
    fun `location resolver rejects file scheme location`() {
        assertThrows(IOException::class.java) {
            resolve("https://test.com", "file:///etc/passwd")
        }
    }

    @Test
    fun `location resolver rejects jar scheme location`() {
        assertThrows(IOException::class.java) {
            resolve("https://test.com", "jar:file:///tmp/x.jar!/feed.xml")
        }
    }

    @Test
    fun `location resolver throws IOException for invalid location`() {
        assertThrows(IOException::class.java) {
            resolve("https://test.com", "https://other.com/a b")
        }
    }
}
