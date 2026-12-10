package com.munzenberger.feed.handler

import com.munzenberger.feed.FeedContext
import com.munzenberger.feed.Item
import com.munzenberger.feed.ItemProcessorEvent
import com.munzenberger.feed.client.Response
import com.munzenberger.feed.client.URLClient
import com.munzenberger.feed.filterForPath
import com.munzenberger.feed.formatAsSize
import com.munzenberger.feed.formatAsTime
import com.munzenberger.feed.formatln
import com.munzenberger.feed.print
import com.munzenberger.feed.println
import okio.buffer
import okio.sink
import okio.source
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.FileTime
import java.util.UUID
import java.util.function.Consumer

class DownloadEnclosures : ItemHandler {
    var targetDirectory: String = "."
    var parameters: Map<String, String> = emptyMap()

    override fun execute(
        context: FeedContext,
        item: Item,
        eventConsumer: Consumer<ItemProcessorEvent>,
    ) {
        val responses =
            item.enclosures.map { enclosure ->
                {
                    eventConsumer.print("Resolving enclosure source... ")

                    URLClient().connect(enclosure.url.withQueryParameters(parameters).toURL()).also { response ->
                        eventConsumer.println(response.resolvedUrl)
                    }
                }
            }

        executeForResponses(responses, item, eventConsumer)
    }

    // Downloads every enclosure to a temp file first and only moves them to their final
    // names once all of them have succeeded, so a failed item leaves nothing behind and
    // a retry doesn't duplicate enclosures that were already saved.
    internal fun executeForResponses(
        responses: List<() -> Response>,
        item: Item,
        eventConsumer: Consumer<ItemProcessorEvent>,
    ) {
        val pending = mutableListOf<PendingDownload>()

        deletingTempFilesOnFailure({ pending }) {
            responses.forEach { pending += downloadResponse(it.invoke(), item, eventConsumer) }
        }

        // remove each download as it's committed, so a failure only cleans up the rest
        deletingTempFilesOnFailure({ pending }) {
            while (pending.isNotEmpty()) {
                commit(pending.first(), eventConsumer)
                pending.removeAt(0)
            }
        }
    }

    // downloads to a temp file in the target directory and closes the response when done,
    // including when the download fails
    internal fun downloadResponse(
        response: Response,
        item: Item,
        eventConsumer: Consumer<ItemProcessorEvent>,
    ): PendingDownload =
        response.use {
            response.contentDisposition.value?.let {
                eventConsumer.println("Content-Disposition: $it")
            }

            val target = targetFileFor(response.filename)
            val download = PendingDownload(target.resolveSibling(".download-${UUID.randomUUID()}.part"), target)
            val temp = download.temp

            deletingTempFilesOnFailure({ listOf(download) }) {
                eventConsumer.print("Downloading to $target... ")

                val result = profile { download(response.inStream, temp) }

                eventConsumer.formatln(
                    "%s transferred in %s.",
                    result.first.formatAsSize(),
                    result.second.formatAsTime(),
                )

                // set on the temp file, the move to the target preserves it
                item.timestampAsInstant?.let {
                    try {
                        Files.setLastModifiedTime(temp, FileTime.fromMillis(it.toEpochMilli()))
                    } catch (e: IOException) {
                        eventConsumer.println("Could not set last modified time on file $target, ${e.message}")
                    }
                }
            }

            download
        }

    private fun commit(
        download: PendingDownload,
        eventConsumer: Consumer<ItemProcessorEvent>,
    ) {
        // the target may have been created since the download started, e.g. by another
        // enclosure of this item with the same filename
        val target =
            if (Files.exists(download.target)) {
                targetFileFor(download.target.fileName.toString()).also {
                    eventConsumer.println("${download.target} already exists, saving to $it")
                }
            } else {
                download.target
            }

        try {
            Files.move(download.temp, target, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: AtomicMoveNotSupportedException) {
            // e.g. on some network file systems
            Files.move(download.temp, target)
        }
    }

    internal fun targetFileFor(filename: String): Path {
        val targetDir = Paths.get(targetDirectory).toAbsolutePath().normalize()
        var targetFile = targetDir.resolveWithinDir(filename)

        if (Files.exists(targetFile)) {
            // insert a timestamp into the filename to make it unique

            var name = filename
            var extension = ""

            val i = filename.lastIndexOf('.')
            if (i > 0) {
                name = filename.substring(0, i)
                extension = filename.substring(i)
            }

            val uniqueFilename = name + "-" + System.currentTimeMillis() + extension

            targetFile = targetDir.resolveWithinDir(uniqueFilename)

            if (Files.exists(targetFile)) {
                throw IOException("Local file already exists: $targetFile")
            }
        }

        return targetFile
    }
}

internal data class PendingDownload(
    val temp: Path,
    val target: Path,
)

// runs the block, deleting the temp files of the downloads if it fails
private inline fun <T> deletingTempFilesOnFailure(
    downloads: () -> List<PendingDownload>,
    block: () -> T,
): T {
    var succeeded = false
    try {
        return block().also { succeeded = true }
    } finally {
        if (!succeeded) {
            // best effort, so a cleanup failure doesn't mask the original exception
            downloads().forEach { runCatching { Files.deleteIfExists(it.temp) } }
        }
    }
}

private fun Path.resolveWithinDir(filename: String): Path {
    val resolved = resolve(filename).normalize()

    if (resolved.parent != this) {
        throw IOException("Filename resolves outside of the target directory: $filename")
    }

    return resolved
}

internal fun String.withQueryParameters(parameters: Map<String, String>): URI {
    if (parameters.isEmpty()) return URI.create(this)

    val encoded =
        parameters.entries.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }

    val separator = if (URI.create(this).rawQuery == null) "?" else "&"

    return URI.create("$this$separator$encoded")
}

internal val Response.filename: String
    // use the filename from the content disposition header, if present
    get() = contentDisposition.filename?.filterForPath() ?: resolvedUrl.filename

internal val URL.filename: String
    get() = this.path.urlDecode().substringAfterLast('/')

private fun String.urlDecode(encoding: String = "UTF-8"): String {
    // handles nested URLs
    return when (val decoded = URLDecoder.decode(this, encoding)) {
        this -> this
        else -> decoded.urlDecode(encoding)
    }
}

private fun download(
    inStream: InputStream,
    target: Path,
): Long {
    val inputSource = inStream.source().buffer()
    // CREATE_NEW so a temp file is never shared, with default permissions (unlike Files.createTempFile)
    val outputSink = target.sink(StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE).buffer()

    return inputSource.use { input ->
        outputSink.use { output ->
            input.readAll(output)
        }
    }
}

private fun <T> profile(block: () -> T): Pair<T, Long> {
    val start = System.currentTimeMillis()
    val v = block.invoke()
    val time = System.currentTimeMillis() - start
    return v to time
}
