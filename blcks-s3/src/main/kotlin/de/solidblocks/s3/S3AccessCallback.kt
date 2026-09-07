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
}

enum class S3AccessResult {
    GRANTED,

    /** The caller may not perform this operation, rejected with `403 AccessDenied`. */
    DENIED,

    /** The bucket does not exist for this caller, rejected with `404 NoSuchBucket`. */
    NO_SUCH_BUCKET,
}

interface S3AccessCallback {
    /**
     * Secret key for a SigV4 access key id on [bucket], or `null` when the access key is unknown or
     * does not belong to the bucket, which rejects the request with `InvalidAccessKeyId`. [bucket]
     * is `null` for a request that addresses none.
     */
    fun resolveSecretKey(
        accessKeyId: String,
        bucket: String?,
    ): String?

    /**
     * Called for every request after its signature was verified. A bucket exists as far as this
     * callback says it does; [S3AccessResult.NO_SUCH_BUCKET] signals an unknown one.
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
