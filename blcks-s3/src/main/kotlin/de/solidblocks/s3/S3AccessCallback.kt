package de.solidblocks.s3

enum class S3Operation {
    LIST_OBJECTS,
    GET_OBJECT,
    HEAD_OBJECT,
    PUT_OBJECT,
    DELETE_OBJECT,
    CREATE_MULTIPART_UPLOAD,
    UPLOAD_PART,
    COMPLETE_MULTIPART_UPLOAD,
    ABORT_MULTIPART_UPLOAD,
    LIST_PARTS,
}

enum class S3AccessResult {
    /** The request may proceed. */
    GRANTED,

    /** The caller may not perform this operation, rejected with `403 AccessDenied`. */
    DENIED,

    /** The bucket does not exist for this caller, rejected with `404 NoSuchBucket`. */
    NO_SUCH_BUCKET,
}

/**
 * Application supplied access control for the S3 API. The embedding application provides
 * this as a bean, the module contains no static credential or bucket configuration.
 */
interface S3AccessCallback {
    /**
     * Secret key for a SigV4 access key id on [bucket], or `null` when the access key is
     * unknown or does not belong to the bucket (the request is rejected with
     * `InvalidAccessKeyId`). [bucket] is `null` for requests not addressing a bucket.
     */
    fun resolveSecretKey(
        accessKeyId: String,
        bucket: String?,
    ): String?

    /**
     * Called for every request after its signature was verified. Buckets only exist as
     * far as this callback says they do - [S3AccessResult.NO_SUCH_BUCKET] is the way to
     * signal an unknown bucket to the caller.
     *
     * @param key the object key, `null` for bucket level operations like [S3Operation.LIST_OBJECTS]
     */
    fun checkAccess(
        accessKeyId: String,
        bucket: String,
        operation: S3Operation,
        key: String?,
    ): S3AccessResult
}
