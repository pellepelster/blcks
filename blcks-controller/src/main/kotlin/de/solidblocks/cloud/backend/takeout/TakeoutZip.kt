package de.solidblocks.cloud.backend.takeout

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Writes entries into an open archive. Content is streamed rather than handed over as
 * bytes, because a takeout is as large as the service's data and nothing here may sit in
 * memory.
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

    fun json(
        name: String,
        value: Any,
    ) {
        zip.putNextEntry(ZipEntry(validName(name)))
        zip.write(mapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(value))
        zip.closeEntry()
    }

    /**
     * Entry names come from data the tenant uploaded, and an archive is extracted on
     * someone else's machine - an absolute or climbing path is the zip-slip that writes
     * outside the extraction directory.
     */
    private fun validName(name: String): String {
        require(name.isNotBlank()) { "zip entry name must not be blank" }
        require(!name.startsWith("/")) { "zip entry name '$name' must be relative" }
        require(name.split("/").none { it == ".." }) { "zip entry name '$name' must not climb out" }
        return name
    }
}

/**
 * Assembles the archive into [target] and hands [block] a sink to fill it. Writing into a
 * stream rather than a file is what lets the archive go straight into the blob store, which
 * discards it if [block] fails - so nothing here has to clean up after a failure.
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
