package de.solidblocks.storage

import java.io.InputStream
import java.io.OutputStream
import java.time.Instant

data class BlobInfo(
    val size: Long,
    val lastModified: Instant,
)

data class BlobListEntry(
    val segments: List<String>,
    val size: Long,
    val lastModified: Instant,
) {
    val path get() = segments.joinToString("/")
}

/**
 * Raw tenant separated binary storage. All content is streamed, so an implementation must not
 * buffer a whole blob in memory, and writes are atomic, so a reader never sees a partial blob. A
 * write that returned is durable: callers commit rows referencing the blob right after, and a
 * crash must not keep the row and lose the bytes.
 */
interface BinaryStorage {
    fun write(
        path: BlobPath,
        content: InputStream,
    ): BlobInfo

    /**
     * Writes whatever [content] pushes into the stream it is handed, for a producer that writes
     * rather than reads. The implementation closes the stream; a [content] that throws leaves no
     * blob behind and the exception reaches the caller.
     */
    fun write(
        path: BlobPath,
        content: (OutputStream) -> Unit,
    ): BlobInfo

    /** null when the blob does not exist */
    fun open(path: BlobPath): InputStream?

    /**
     * At most [length] bytes of the blob from [offset], for a reader that wants part of it, such as
     * a resumed download. Null when the blob does not exist.
     *
     * The range is clamped to what the blob holds, so a length past the end reads to the end and an
     * offset at or past it gives an empty stream. A caller that has to tell those apart, such as an
     * HTTP range request answering 416, stats the blob first.
     */
    fun openRange(
        path: BlobPath,
        offset: Long,
        length: Long,
    ): InputStream?

    fun stat(path: BlobPath): BlobInfo?

    /** Idempotent, deleting a missing blob is not an error. */
    fun delete(path: BlobPath)

    /** Deletes all blobs below [path]; idempotent. */
    fun deleteTree(path: BlobPath)

    /** All blobs below [prefix] as paths relative to it, sorted by their joined path. */
    fun list(prefix: BlobPath): List<BlobListEntry>
}
