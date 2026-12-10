package com.munzenberger.feed.handler

import com.munzenberger.feed.FeedContext
import com.munzenberger.feed.Item
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class SendEmailTest {
    @Test
    fun `it should format an Item into an email message`() {
        val context =
            mockk<FeedContext> {
                every { sourceName } returns "test source"
            }

        val item =
            Item(
                title = "Test email title",
                content = "Test email content",
                link = "Test email link",
                guid = "Test email guid",
                timestamp = "2023-02-23T20:48:53+00:00",
                enclosures = emptyList(),
                categories = emptyList(),
            )

        val message = item.toHtmlMessage(SendEmail.templateURL, context)

        val expected =
            """
            
            <html>
            	<head></head>
            	<body>
            		<div>
            				Test email content
            		</div>
            		<hr>
            		<div>
            				<p>Article: <a href="Test email link">Test email link</a></p>
            		</div>
            	</body>
            </html>
            <!-- Feed source: test source -->
            <!-- Item ID: Test email guid -->

            """.trimIndent()

        assertEquals(
            normalizeLineEndings(expected),
            normalizeLineEndings(message),
        )
    }

    @Test
    fun `it leaves ASCII unchanged when encoding for email`() {
        assertEquals("<p>Hello, world!</p>", "<p>Hello, world!</p>".encodeForEmail())
    }

    @Test
    fun `it encodes non-ASCII characters as decimal references`() {
        assertEquals("caf&#233;", "café".encodeForEmail())
    }

    @Test
    fun `it encodes a supplementary character as a single reference`() {
        assertEquals("hi &#128512;", "hi 😀".encodeForEmail())
    }

    @Test
    fun `it encodes with ASCII digits regardless of the default locale`() {
        val default = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("ar-EG"))
            assertEquals("&#233;", "é".encodeForEmail())
        } finally {
            Locale.setDefault(default)
        }
    }
}

private fun normalizeLineEndings(s: String) = s.replace("\r\n", "\n")
