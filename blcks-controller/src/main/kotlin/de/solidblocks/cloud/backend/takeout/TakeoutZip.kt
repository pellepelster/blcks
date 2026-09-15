package de.solidblocks.cloud.backend.takeout

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Counts what passes through and turns [close] into a flush: a producer handed one entry of an
 * archive must not be able to close the archive itself.
 */
private class CountingOutputStream(
    private val delegate: OutputStream,
) : OutputStream() {
    var count = 0L
        private set

    override fun write(byte: Int) {
        delegate.write(byte)
        count++
    }

    override fun write(
        buffer: ByteArray,
        offset: Int,
        length: Int,
    ) {
        delegate.write(buffer, offset, length)
        count += length
    }

    override fun flush() = delegate.flush()

    override fun close() = delegate.flush()
}

/** What a tool that unpacks an archive reads as a path separator, on any of the systems it runs on. */
private val SEPARATORS = Regex("[/\\\\]")

/** `c:` at the start of a name, which windows reads as an absolute path rather than a relative one. */
private val DRIVE_LETTER = Regex("^[A-Za-z]:")

/**
 * Writes entries into an open archive. Content is streamed rather than handed over as bytes,
 * because a takeout is as large as the service's data.
 */
class TakeoutZipSink internal constructor(
    private val zip: ZipOutputStream,
    private val mapper: ObjectMapper,
) {
    fun entry(
        name: String,
        lastModified: Instant? = null,
        content: () -> InputStream,
    ) {
        zip.putNextEntry(
            ZipEntry(validName(name)).apply {
                lastModified?.let { time = it.toEpochMilli() }
            },
        )
        content().use { it.copyTo(zip) }
        zip.closeEntry()
    }

    /**
     * Opens an entry and hands [content] the stream to fill it, for a producer that writes rather
     * than reads. Returns the bytes it wrote, the only place they can be counted, because the
     * archive knows the compressed size.
     *
     * [compress] off stores the entry as it arrives, for content a producer already compressed.
     */
    fun stream(
        name: String,
        lastModified: Instant? = null,
        compress: Boolean = true,
        content: (OutputStream) -> Unit,
    ): Long {
        // the level applies to entries opened after it is set, so it goes before putNextEntry
        // and is put back before anything else is written
        if (!compress) zip.setLevel(Deflater.NO_COMPRESSION)

        try {
            zip.putNextEntry(
                ZipEntry(validName(name)).apply {
                    lastModified?.let { time = it.toEpochMilli() }
                },
            )

            val counting = CountingOutputStream(zip)
            content(counting)
            zip.closeEntry()

            return counting.count
        } finally {
            if (!compress) zip.setLevel(Deflater.DEFAULT_COMPRESSION)
        }
    }

    fun json(
        name: String,
        value: Any,
    ) {
        zip.putNextEntry(ZipEntry(validName(name)))
        zip.write(mapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(value))
        zip.closeEntry()
    }

    /**
     * Entry names come from data the tenant uploaded, and an archive is extracted elsewhere. An
     * absolute or climbing path is the zip-slip that writes outside the extraction directory.
     *
     * A zip entry name uses `/`, and that is the only separator this writes. A `\` is legal in
     * an object key, and a tool that extracts on windows reads it as a separator, so a name is
     * examined with `\` counted as one: `..\..\escape` is one segment to a split on `/` alone,
     * and climbs two directories to the tool that unpacks it. The name is refused rather than
     * rewritten, because a rewrite would put two different keys in one entry.
     */
    private fun validName(name: String): String {
        require(name.isNotBlank()) { "zip entry name must not be blank" }
        require(!name.startsWith("/") && !name.startsWith("\\")) { "zip entry name '$name' must be relative" }
        require(SEPARATORS.split(name).none { it == ".." }) { "zip entry name '$name' must not climb out" }
        require(!DRIVE_LETTER.containsMatchIn(name)) { "zip entry name '$name' must name no drive" }
        return name
    }
}

/**
 * Assembles the archive into [target] and hands [block] a sink to fill it. Writing into a stream
 * rather than a file lets the archive go straight into the blob store, which discards it if [block]
 * fails, so nothing here cleans up.
 */
fun writeTakeoutZip(
    target: OutputStream,
    block: (TakeoutZipSink) -> Unit,
) {
    val mapper = jacksonObjectMapper()
    ZipOutputStream(target.buffered()).use { zip ->
        block(TakeoutZipSink(zip, mapper))
    }
}
