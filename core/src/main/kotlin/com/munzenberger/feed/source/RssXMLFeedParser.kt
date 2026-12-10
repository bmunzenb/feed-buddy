package com.munzenberger.feed.source

import com.munzenberger.feed.Enclosure
import com.munzenberger.feed.Feed
import com.munzenberger.feed.Item
import javax.xml.namespace.QName
import javax.xml.stream.XMLEventReader
import javax.xml.stream.events.Attribute
import javax.xml.stream.events.StartElement

private class RssChannel {
    var title = ""
    val items = mutableListOf<RssItem>()
}

private class RssItem {
    var title = ""
    var description = ""
    var link = ""
    var guid = ""
    var pubDate = ""
    val enclosures = mutableListOf<RssEnclosure>()
    val categories = mutableListOf<String>()
}

private class RssEnclosure {
    var url = ""
}

private fun RssChannel.toFeed() =
    Feed(
        title = title,
        items = items.map { it.toItem() },
    )

private fun RssItem.toItem() =
    Item(
        title = title,
        content = description,
        link = link,
        guid = guid,
        timestamp = pubDate,
        enclosures = enclosures.map { Enclosure(it.url) },
        categories = categories,
    )

internal object RssXMLFeedParser : XMLFeedParser {
    private const val CHANNEL = "channel"
    private const val TITLE = "title"
    private const val ITEM = "item"
    private const val DESCRIPTION = "description"
    private const val LINK = "link"
    private const val GUID = "guid"
    private const val PUBDATE = "pubDate"
    private const val ENCLOSURE = "enclosure"
    private const val URL = "url"
    private const val CATEGORY = "category"

    private const val CONTENT_NAMESPACE = "http://purl.org/rss/1.0/modules/content/"
    private const val ENCODED = "encoded"

    override fun parse(eventReader: XMLEventReader): Feed {
        val channel = RssChannel()

        while (eventReader.hasNext()) {
            val event = eventReader.nextEvent()

            if (event.isStartElement && event.asStartElement().name.isCore(CHANNEL)) {
                parseChannel(channel, eventReader)
            }
        }

        return channel.toFeed()
    }

    private fun parseChannel(
        channel: RssChannel,
        eventReader: XMLEventReader,
    ) {
        while (eventReader.hasNext()) {
            val event = eventReader.nextEvent()

            if (event.isStartElement) {
                val name = event.asStartElement().name

                when {
                    name.isCore(TITLE) -> channel.title = parseCharacterData(eventReader)
                    name.isCore(ITEM) -> channel.items += RssItem().apply { parseItem(this, eventReader) }
                    // skip the whole subtree so nested elements, like <image><title>,
                    // are not mistaken for channel fields
                    else -> skipElement(eventReader)
                }
            }

            if (event.isEndElement && event.asEndElement().name.isCore(CHANNEL)) {
                return
            }
        }
    }

    private fun parseItem(
        item: RssItem,
        eventReader: XMLEventReader,
    ) {
        while (eventReader.hasNext()) {
            val event = eventReader.nextEvent()

            if (event.isStartElement) {
                val startElement = event.asStartElement()
                val name = startElement.name

                when {
                    name.isCore(TITLE) -> item.title = parseCharacterData(eventReader)
                    name.isCore(DESCRIPTION) -> item.description = parseCharacterData(eventReader)
                    name.isCore(LINK) -> item.link = parseCharacterData(eventReader)
                    name.isCore(GUID) -> item.guid = parseCharacterData(eventReader)
                    name.isCore(PUBDATE) -> item.pubDate = parseCharacterData(eventReader)
                    name.isCore(CATEGORY) -> item.categories += parseCharacterData(eventReader)
                    name.isCore(ENCLOSURE) -> {
                        item.enclosures += RssEnclosure().apply { parseEnclosure(this, startElement) }
                        skipElement(eventReader)
                    }
                    // some feeds embed html in <content:encoded>
                    name.namespaceURI == CONTENT_NAMESPACE && name.localPart == ENCODED ->
                        item.description = parseCharacterData(eventReader)
                    // ignore elements from other namespaces (media, itunes, atom, ...) and unknown core elements
                    else -> skipElement(eventReader)
                }
            }

            if (event.isEndElement && event.asEndElement().name.isCore(ITEM)) {
                return
            }
        }
    }

    /**
     * RSS 2.0 core elements have no namespace.
     */
    private fun QName.isCore(localName: String) = namespaceURI.isNullOrEmpty() && localPart == localName

    /**
     * Consumes events up to and including the end element matching the start element just read.
     */
    private fun skipElement(eventReader: XMLEventReader) {
        var depth = 1
        while (eventReader.hasNext()) {
            val event = eventReader.nextEvent()
            when {
                event.isStartElement -> depth++
                event.isEndElement -> if (--depth == 0) return
            }
        }
    }

    private fun parseEnclosure(
        enclosure: RssEnclosure,
        startElement: StartElement,
    ) {
        val attributes = startElement.attributes

        while (attributes.hasNext()) {
            val attr = attributes.next() as Attribute
            when (attr.name.localPart) {
                URL -> enclosure.url = attr.value
            }
        }
    }
}
