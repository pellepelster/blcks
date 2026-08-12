package de.solidblocks.s3.storage

/**
 * Maps a wire-level bucket name to the relative path (unix-style, `/`-separated) of the
 * bucket's storage below the backend's root, or `null` when the bucket does not exist.
 * The default is the flat layout (`bucket` → `bucket`); an embedding application can
 * provide its own mapping to place buckets anywhere below the root.
 */
fun interface S3BucketPathResolver {
    fun resolve(bucket: String): String?

    companion object {
        /** The flat default: every bucket is a directory directly below the root. */
        val FLAT = S3BucketPathResolver { bucket -> bucket }
    }
}
