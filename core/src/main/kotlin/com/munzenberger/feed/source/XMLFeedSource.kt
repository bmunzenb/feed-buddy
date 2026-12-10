package com.munzenberger.feed.source

import com.ctc.wstx.stax.WstxInputFactory
import com.munzenberger.feed.Feed
import com.munzenberger.feed.client.URLClient
import com.munzenberger.feed.client.URLClientDefaults
import java.net.URL
import javax.xml.stream.XMLEventReader
import javax.xml.stream.events.StartElement

class XMLFeedSource(
    private val source: URL,
    private val userAgent: String? = null,
) : FeedSource {
    private val factory = WstxInputFactory.newFactory()

    override val name: String = source.toExternalForm()

    override fun read(): Feed =
        URLClient(userAgent ?: URLClientDefaults.userAgent).connect(source).use { response ->
            val reader = XMLFilterReader(response.inStream, response.encoding)

            val eventReader = factory.createXMLEventReader(reader)

            try {
                // inspect the first element to determine the feed type
                val firstElement = firstElement(eventReader)

                val parser =
                    when (val type = firstElement.name.localPart) {
                        "rss" -> RssXMLFeedParser
                        "feed" -> AtomXMLFeedParser
                        else -> throw IllegalArgumentException("No parser available for feed type '$type'")
                    }

                parser.parse(eventReader, firstElement)
            } finally {
                // closing the event reader does not close the underlying stream; the response handles that
                eventReader.close()
            }
        }

    private fun firstElement(eventReader: XMLEventReader): StartElement {
        while (eventReader.hasNext()) {
            val event = eventReader.nextEvent()
            if (event.isStartElement) {
                return event.asStartElement()
            }
        }
        throw IllegalStateException("End of document before start element.")
    }
}
