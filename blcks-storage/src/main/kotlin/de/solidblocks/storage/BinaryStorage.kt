package de.solidblocks.storage

import java.io.InputStream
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
 * Raw tenant separated binary storage. All content is streamed - implementations must not
 * buffer whole blobs in memory - and writes are atomic: a reader never observes a partially
 * written blob.
 */
interface BinaryStorage {
    fun write(
        path: BlobPath,
        content: InputStream,
    ): BlobInfo

    /** null when the blob does not exist */
    fun open(path: BlobPath): InputStream?

    fun stat(path: BlobPath): BlobInfo?

    /** Idempotent, deleting a missing blob is not an error. */
    fun delete(path: BlobPath)

    /** Deletes all blobs below [path]; idempotent. */
    fun deleteTree(path: BlobPath)

    /** All blobs below [prefix] as paths relative to it, sorted by their joined path. */
    fun list(prefix: BlobPath): List<BlobListEntry>
}
