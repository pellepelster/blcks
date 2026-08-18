package de.solidblocks.cloud.backend.takeout

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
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

    /** A json entry, for the manifest describing what the archive holds. */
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
 * Creates the archive at [target] and hands [block] a sink to fill it. The file is left
 * behind on failure for the caller to remove, which keeps the cleanup in one place -
 * the job already has to handle a manager that fails halfway.
 */
fun writeTakeoutZip(
    target: Path,
    block: (TakeoutZipSink) -> Unit,
) {
    val mapper = jacksonObjectMapper()
    ZipOutputStream(Files.newOutputStream(target).buffered()).use { zip ->
        block(TakeoutZipSink(zip, mapper))
    }
}
