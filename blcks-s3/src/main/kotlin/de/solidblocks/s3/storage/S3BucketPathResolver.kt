package de.solidblocks.s3.storage

import de.solidblocks.storage.BlobPath

/**
 * Maps a wire-level bucket name to the [BlobPath] the bucket's storage lives at, or `null` when
 * the bucket does not exist. Every bucket is therefore owned by a tenant - the storage layer has
 * no untenanted location to put one.
 */
fun interface S3BucketPathResolver {
    fun resolve(bucket: String): BlobPath?
}
