package de.solidblocks.s3.storage

import de.solidblocks.storage.BlobPath

fun interface S3BucketPathResolver {
    fun resolve(bucket: String): BlobPath?
}
