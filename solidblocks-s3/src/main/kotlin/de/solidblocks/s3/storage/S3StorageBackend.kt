package de.solidblocks.s3.storage

import java.io.InputStream
import java.time.Instant

/**
 * Mutable metadata supplied by the client when an object is created.
 */
data class ObjectMetadata(
    val contentType: String? = null,
    val cacheControl: String? = null,
    val contentEncoding: String? = null,
    val userMetadata: Map<String, String> = emptyMap(),
)

/**
 * Immutable attributes of a stored object.
 */
data class StoredObjectInfo(
    val key: String,
    val etag: String,
    val size: Long,
    val lastModified: Instant,
    val metadata: ObjectMetadata,
)

/**
 * A stored object plus access to its content.
 */
data class StoredObject(
    val info: StoredObjectInfo,
    private val opener: () -> InputStream,
) {
    fun open(): InputStream = opener()
}

data class PutResult(
    val etag: String,
)

data class ObjectListing(
    val objects: List<StoredObjectInfo>,
    val commonPrefixes: List<String>,
    val isTruncated: Boolean,
    val nextContinuationToken: String?,
)

data class PartRef(
    val partNumber: Int,
    val etag: String,
)

data class PartInfo(
    val partNumber: Int,
    val etag: String,
    val size: Long,
    val lastModified: Instant,
)

class NoSuchBucketException(
    val bucket: String,
) : RuntimeException("invalid bucket name '$bucket'")

class NoSuchUploadException(
    val uploadId: String,
) : RuntimeException("upload '$uploadId' does not exist")

class InvalidKeyException(
    val key: String,
) : RuntimeException("invalid object key '$key'")

class InvalidPartException(
    message: String,
) : RuntimeException(message)

/**
 * Pluggable storage for the S3 compatible API. All content is streamed, implementations
 * must not buffer whole objects in memory. Buckets are provisioned on first access —
 * whether a caller may touch a bucket is decided by the [de.solidblocks.s3.S3AccessCallback],
 * not the storage. Operations throw [NoSuchBucketException] for invalid bucket names and
 * [InvalidKeyException] for unsafe keys.
 */
interface S3StorageBackend {
    fun putObject(
        bucket: String,
        key: String,
        content: InputStream,
        metadata: ObjectMetadata,
    ): PutResult

    fun getObject(
        bucket: String,
        key: String,
    ): StoredObject?

    fun headObject(
        bucket: String,
        key: String,
    ): StoredObjectInfo?

    /** Idempotent, deleting a missing key is not an error. */
    fun deleteObject(
        bucket: String,
        key: String,
    )

    /** Deletes the bucket with all its objects; idempotent, a missing bucket is not an error. */
    fun deleteBucket(bucket: String)

    fun listObjects(
        bucket: String,
        prefix: String?,
        delimiter: String?,
        startAfter: String?,
        maxKeys: Int,
    ): ObjectListing

    /** @return the upload id */
    fun createMultipartUpload(
        bucket: String,
        key: String,
        metadata: ObjectMetadata,
    ): String

    /** @return the part's etag */
    fun uploadPart(
        bucket: String,
        uploadId: String,
        partNumber: Int,
        content: InputStream,
    ): String

    fun completeMultipartUpload(
        bucket: String,
        uploadId: String,
        parts: List<PartRef>,
    ): PutResult

    fun abortMultipartUpload(
        bucket: String,
        uploadId: String,
    )

    fun listParts(
        bucket: String,
        uploadId: String,
    ): List<PartInfo>
}
