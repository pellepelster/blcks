package de.solidblocks.cloud.backend.takeout

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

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

private val SEPARATORS = Regex("[/\\\\]")

private val DRIVE_LETTER = Regex("^[A-Za-z]:")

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

    fun stream(
        name: String,
        lastModified: Instant? = null,
        compress: Boolean = true,
        content: (OutputStream) -> Unit,
    ): Long {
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

    private fun validName(name: String): String {
        require(name.isNotBlank()) { "zip entry name must not be blank" }
        require(!name.startsWith("/") && !name.startsWith("\\")) { "zip entry name '$name' must be relative" }
        require(SEPARATORS.split(name).none { it == ".." }) { "zip entry name '$name' must not climb out" }
        require(!DRIVE_LETTER.containsMatchIn(name)) { "zip entry name '$name' must name no drive" }
        return name
    }
}

fun writeTakeoutZip(
    target: OutputStream,
    block: (TakeoutZipSink) -> Unit,
) {
    val mapper = jacksonObjectMapper()
    ZipOutputStream(target.buffered()).use { zip ->
        block(TakeoutZipSink(zip, mapper))
    }
}
