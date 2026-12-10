package com.munzenberger.feed.source

import com.munzenberger.feed.Feed
import javax.xml.stream.XMLEventReader
import javax.xml.stream.events.StartElement

interface XMLFeedParser {
    /**
     * Parses the feed whose root element, [root], has already been read from [eventReader].
     */
    fun parse(
        eventReader: XMLEventReader,
        root: StartElement,
    ): Feed

    fun parseCharacterData(eventReader: XMLEventReader) =
        buildString {
            var event = eventReader.nextEvent()
            while (event.isCharacters) {
                val data = event.asCharacters().data
                append(data)
                event = eventReader.nextEvent()
            }
        }

    /**
     * Consumes events up to and including the end element matching the start element just read.
     */
    fun skipElement(eventReader: XMLEventReader) {
        var depth = 1
        while (eventReader.hasNext()) {
            val event = eventReader.nextEvent()
            when {
                event.isStartElement -> depth++
                event.isEndElement -> if (--depth == 0) return
            }
        }
    }
}
