package de.solidblocks.cloud.backend.download

import org.springframework.core.io.InputStreamResource
import org.springframework.core.io.Resource
import org.springframework.http.ContentDisposition
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpRange
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import java.io.InputStream
import java.nio.charset.StandardCharsets

fun blobDownload(
    filename: String,
    sizeBytes: Long,
    rangeHeader: String?,
    open: () -> InputStream?,
    openRange: (offset: Long, length: Long) -> InputStream?,
): ResponseEntity<Resource>? {
    val range = rangeHeader?.let { singleRange(it) }

    if (range == null) {
        val content = open() ?: return null
        return ResponseEntity
            .ok()
            .headers { it.setDownload(filename, sizeBytes) }
            .body(InputStreamResource(content))
    }

    val start = range.getRangeStart(sizeBytes)
    if (start >= sizeBytes) {
        return ResponseEntity
            .status(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE)
            .header(HttpHeaders.CONTENT_RANGE, "bytes */$sizeBytes")
            .build()
    }

    val end = range.getRangeEnd(sizeBytes)
    val length = end - start + 1
    val content = openRange(start, length) ?: return null

    return ResponseEntity
        .status(HttpStatus.PARTIAL_CONTENT)
        .headers {
            it.setDownload(filename, length)
            it.set(HttpHeaders.CONTENT_RANGE, "bytes $start-$end/$sizeBytes")
        }.body(InputStreamResource(content))
}

private fun singleRange(header: String): HttpRange? = runCatching { HttpRange.parseRanges(header) }.getOrNull()?.firstOrNull()

private fun HttpHeaders.setDownload(
    filename: String,
    length: Long,
) {
    contentType = MediaType.APPLICATION_OCTET_STREAM
    contentLength = length
    set(HttpHeaders.ACCEPT_RANGES, "bytes")
    contentDisposition = ContentDisposition.attachment().filename(filename, StandardCharsets.UTF_8).build()
}
