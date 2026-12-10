package com.munzenberger.feed.source

import com.munzenberger.feed.Enclosure
import com.munzenberger.feed.Feed
import com.munzenberger.feed.Item
import java.io.StringWriter
import javax.xml.namespace.QName
import javax.xml.stream.XMLEventReader
import javax.xml.stream.events.Attribute
import javax.xml.stream.events.StartElement

private class AtomFeed {
    var title = ""
    val entries = mutableListOf<AtomEntry>()
}

private class AtomEntry {
    var title = ""
    val links = mutableListOf<AtomLink>()
    var id = ""
    var updated = ""
    var summary = ""
    val contents = mutableListOf<AtomContent>()
    val categories = mutableListOf<AtomCategory>()
}

private class AtomLink {
    var rel = ""
    var type = ""
    var href = ""
}

private class AtomContent {
    var type = ""
    var value = ""
}

private class AtomCategory {
    var term: String = ""
}

private fun AtomFeed.toFeed() =
    Feed(
        title = title,
        items = entries.map { it.toItem() },
    )

private fun AtomEntry.toItem() =
    Item(
        title = title,
        content = contents.firstOrNull { it.value.isNotBlank() }?.value ?: summary,
        link = links.firstOrNull { it.rel.isEmpty() || it.rel == "alternate" }?.href ?: "",
        guid = id,
        timestamp = updated,
        enclosures =
            links
                .filter { it.rel == "enclosure" }
                .map { Enclosure(it.href) },
        categories = categories.map { it.term },
    )

internal object AtomXMLFeedParser : XMLFeedParser {
    private const val TITLE = "title"
    private const val ENTRY = "entry"
    private const val LINK = "link"
    private const val REL = "rel"
    private const val TYPE = "type"
    private const val HREF = "href"
    private const val ID = "id"
    private const val UPDATED = "updated"
    private const val SUMMARY = "summary"
    private const val CONTENT = "content"
    private const val CATEGORY = "category"
    private const val CATEGORY_TERM = "term"
    private const val XHTML = "xhtml"

    override fun parse(
        eventReader: XMLEventReader,
        root: StartElement,
    ): Feed {
        // Atom core elements share the namespace of the root <feed> element. Using it, rather than the
        // Atom 1.0 namespace, supports prefixed elements while still accepting Atom 0.3 and feeds that
        // omit the namespace altogether.
        val atom = AtomNamespace(root.name.namespaceURI.orEmpty())
        val feed = AtomFeed()

        while (eventReader.hasNext()) {
            val event = eventReader.nextEvent()

            if (event.isStartElement) {
                val startElement = event.asStartElement()

                when {
                    atom.matches(startElement.name, TITLE) -> feed.title = parseText(startElement, eventReader)
                    atom.matches(startElement.name, ENTRY) ->
                        feed.entries += AtomEntry().apply { parseEntry(this, atom, eventReader) }
                    // skip the whole subtree so nested and extension elements are not mistaken for feed fields
                    else -> skipElement(eventReader)
                }
            }

            if (event.isEndElement && event.asEndElement().name == root.name) {
                break
            }
        }

        return feed.toFeed()
    }

    private fun parseEntry(
        entry: AtomEntry,
        atom: AtomNamespace,
        eventReader: XMLEventReader,
    ) {
        while (eventReader.hasNext()) {
            val event = eventReader.nextEvent()

            if (event.isStartElement) {
                val startElement = event.asStartElement()
                val name = startElement.name

                when {
                    atom.matches(name, TITLE) -> entry.title = parseText(startElement, eventReader)
                    atom.matches(name, ID) -> entry.id = parseCharacterData(eventReader)
                    atom.matches(name, UPDATED) -> entry.updated = parseCharacterData(eventReader)
                    atom.matches(name, SUMMARY) -> entry.summary = parseMarkup(startElement, eventReader)
                    atom.matches(name, CONTENT) ->
                        entry.contents += AtomContent().apply { parseContent(this, startElement, eventReader) }
                    atom.matches(name, LINK) -> {
                        entry.links += AtomLink().apply { parseLink(this, startElement) }
                        skipElement(eventReader)
                    }
                    atom.matches(name, CATEGORY) -> {
                        entry.categories += AtomCategory().apply { parseCategory(this, startElement) }
                        skipElement(eventReader)
                    }
                    // skip the whole subtree so nested elements, like the <title> and <id> of a <source>,
                    // and extension elements are not mistaken for entry fields
                    else -> skipElement(eventReader)
                }
            }

            if (event.isEndElement && atom.matches(event.asEndElement().name, ENTRY)) {
                return
            }
        }
    }

    private fun parseLink(
        link: AtomLink,
        startElement: StartElement,
    ) {
        val attributes = startElement.attributes

        while (attributes.hasNext()) {
            val attr = attributes.next() as Attribute
            when (attr.name.localPart) {
                REL -> link.rel = attr.value
                TYPE -> link.type = attr.value
                HREF -> link.href = attr.value
            }
        }
    }

    private fun parseContent(
        content: AtomContent,
        startElement: StartElement,
        eventReader: XMLEventReader,
    ) {
        content.type = startElement.typeAttribute()
        content.value = parseMarkup(startElement, eventReader)
    }

    /**
     * Parses a text construct, or content, keeping any XHTML markup.
     * https://datatracker.ietf.org/doc/html/rfc4287#section-3.1
     */
    private fun parseMarkup(
        startElement: StartElement,
        eventReader: XMLEventReader,
    ): String =
        when (startElement.typeAttribute().lowercase()) {
            XHTML -> parseXhtml(eventReader, textOnly = false)
            else -> parseCharacterData(eventReader)
        }

    /**
     * Parses a text construct as plain text, dropping any XHTML markup.
     */
    private fun parseText(
        startElement: StartElement,
        eventReader: XMLEventReader,
    ): String =
        when (startElement.typeAttribute().lowercase()) {
            XHTML -> parseXhtml(eventReader, textOnly = true)
            else -> parseCharacterData(eventReader)
        }

    /**
     * Reads the XHTML inside the element just started, up to and including its matching end element.
     */
    private fun parseXhtml(
        eventReader: XMLEventReader,
        textOnly: Boolean,
    ): String {
        val valueWriter = StringWriter()
        var depth = 1

        while (eventReader.hasNext()) {
            val event = eventReader.nextEvent()

            when {
                event.isStartElement -> depth++
                event.isEndElement -> if (--depth == 0) break
            }

            when {
                !textOnly -> event.writeAsEncodedUnicode(valueWriter)
                event.isCharacters -> valueWriter.write(event.asCharacters().data)
            }
        }

        val value = valueWriter.toString()
        return if (textOnly) value.trim() else value
    }

    private fun parseCategory(
        category: AtomCategory,
        startElement: StartElement,
    ) {
        val attributes = startElement.attributes

        while (attributes.hasNext()) {
            val attr = attributes.next() as Attribute
            when (attr.name.localPart) {
                CATEGORY_TERM -> category.term = attr.value
            }
        }
    }

    private fun StartElement.typeAttribute(): String = getAttributeByName(QName(TYPE))?.value.orEmpty()
}

private class AtomNamespace(
    private val uri: String,
) {
    fun matches(
        name: QName,
        localName: String,
    ) = name.namespaceURI.orEmpty() == uri && name.localPart == localName
}
