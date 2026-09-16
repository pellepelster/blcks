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

/**
 * Serves stored bytes as a download, honouring a `Range` request so an interrupted download can be
 * resumed rather than started again.
 *
 * The bytes are read through the two openers rather than from a file, so only the caller's service
 * knows where they live. [openRange] makes a resumed download cheap by seeking.
 *
 * A malformed range is ignored and the whole blob is sent, as the spec asks; a range starting past
 * the end answers 416 rather than an empty 206. Only the first range of a multi-range request is
 * served, because `multipart/byteranges` buys nothing for a client that resumes a download.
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
    // encoded, not concatenated: the name comes from the uploader, and a `"` or `;` in it must
    // not add a parameter such as a second `filename*`
    contentDisposition = ContentDisposition.attachment().filename(filename, StandardCharsets.UTF_8).build()
}
