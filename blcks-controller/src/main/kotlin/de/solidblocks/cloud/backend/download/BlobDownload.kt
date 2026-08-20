package de.solidblocks.cloud.backend.download

import org.springframework.core.io.InputStreamResource
import org.springframework.core.io.Resource
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpRange
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import java.io.InputStream

/**
 * Serves stored bytes as a download, honouring a `Range` request so an interrupted download of
 * something large can be resumed rather than started again.
 *
 * The bytes are read through the two openers rather than from a file, so the caller's service
 * stays the only thing that knows where they live; [openRange] is what makes a resumed download
 * cheap - it seeks instead of reading past everything before the offset.
 *
 * A malformed range is ignored (the whole blob is sent, which is what the spec asks for), and a
 * range starting past the end is answered with 416 rather than an empty 206. Only the first
 * range of a multi-range request is served: `multipart/byteranges` buys nothing for the clients
 * that resume downloads, and one range is a valid answer to a many-range request.
 */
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

/** The first range of the header, or null when it carries none this can serve. */
private fun singleRange(header: String): HttpRange? = runCatching { HttpRange.parseRanges(header) }.getOrNull()?.firstOrNull()

private fun HttpHeaders.setDownload(
    filename: String,
    length: Long,
) {
    contentType = MediaType.APPLICATION_OCTET_STREAM
    contentLength = length
    // advertised on every response, so a client knows a resumed download is possible before
    // it has to interrupt one
    set(HttpHeaders.ACCEPT_RANGES, "bytes")
    set(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"$filename\"")
}
