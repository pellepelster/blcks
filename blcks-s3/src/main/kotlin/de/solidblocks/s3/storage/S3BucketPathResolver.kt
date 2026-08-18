package de.solidblocks.s3.storage

/**
 * Maps a wire-level bucket name to the path of the bucket's storage relative to the backend root
 * (unix-style), or `null` when the bucket does not exist.
 */
fun interface S3BucketPathResolver {
    fun resolve(bucket: String): String?

    companion object {
        val FLAT = S3BucketPathResolver { bucket -> bucket }
    }
}
