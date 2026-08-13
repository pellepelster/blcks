package de.solidblocks.s3.api

import de.solidblocks.s3.S3AccessCallback
import de.solidblocks.s3.S3AccessResult
import de.solidblocks.s3.S3Operation
import de.solidblocks.s3.auth.S3AuthenticationToken
import de.solidblocks.s3.storage.FilesystemStorageBackend
import de.solidblocks.s3.storage.ObjectMetadata
import de.solidblocks.s3.storage.PartRef
import de.solidblocks.s3.storage.S3StorageBackend
import de.solidblocks.s3.storage.StoredObjectInfo
import jakarta.servlet.http.HttpServletRequest
import org.springframework.core.io.InputStreamResource
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestMethod
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/**
 * The S3 compatible REST API — the operation subset `hugo deploy` (gocloud.dev `s3blob`)
 * and comparable AWS SDK clients need. Operations are dispatched S3 style via query
 * parameters (`?uploads`, `?uploadId=…`) using `params` conditions on the mappings.
 */
@RestController
@RequestMapping("/s3")
class S3Controller(
    private val storage: S3StorageBackend,
    private val accessCallback: S3AccessCallback,
) {
    @GetMapping("/{bucket}", produces = [MediaType.APPLICATION_XML_VALUE])
    fun listObjects(
        @PathVariable bucket: String,
        @RequestParam(required = false) prefix: String?,
        @RequestParam(required = false) delimiter: String?,
        @RequestParam(name = "max-keys", required = false) maxKeys: Int?,
        @RequestParam(name = "continuation-token", required = false) continuationToken: String?,
        @RequestParam(name = "start-after", required = false) startAfter: String?,
    ): String {
        checkAccess(bucket, S3Operation.LIST_OBJECTS, null)

        val effectiveStartAfter =
            continuationToken?.let {
                FilesystemStorageBackend.decodeToken(it) ?: throw S3Exception.invalidRequest("invalid continuation token")
            } ?: startAfter
        val effectiveMaxKeys = (maxKeys ?: 1000).coerceIn(0, 1000)

        val listing =
            storage.listObjects(
                bucket = bucket,
                prefix = prefix?.ifEmpty { null },
                delimiter = delimiter?.ifEmpty { null },
                startAfter = effectiveStartAfter,
                maxKeys = effectiveMaxKeys,
            )

        return S3Xml.toXml(
            ListBucketResult(
                name = bucket,
                prefix = prefix ?: "",
                delimiter = delimiter?.ifEmpty { null },
                startAfter = startAfter,
                continuationToken = continuationToken,
                nextContinuationToken = listing.nextContinuationToken,
                keyCount = listing.objects.size + listing.commonPrefixes.size,
                maxKeys = effectiveMaxKeys,
                isTruncated = listing.isTruncated,
                contents =
                    listing.objects.map {
                        ListBucketResult.Contents(
                            key = it.key,
                            lastModified = S3Xml.timestamp(it.lastModified),
                            etag = S3Xml.quote(it.etag),
                            size = it.size,
                        )
                    },
                commonPrefixes = listing.commonPrefixes.map { ListBucketResult.CommonPrefix(it) },
            ),
        )
    }

    @PutMapping("/{bucket}/{*key}", params = ["partNumber", "uploadId"])
    fun uploadPart(
        @PathVariable bucket: String,
        @PathVariable key: String,
        @RequestParam partNumber: Int,
        @RequestParam uploadId: String,
        request: HttpServletRequest,
    ): ResponseEntity<Void> {
        checkAccess(bucket, S3Operation.UPLOAD_PART, objectKey(key))

        val etag = storage.uploadPart(bucket, uploadId, partNumber, request.inputStream)
        return ResponseEntity.ok().eTag(S3Xml.quote(etag)).build()
    }

    @PutMapping("/{bucket}/{*key}")
    fun putObject(
        @PathVariable bucket: String,
        @PathVariable key: String,
        request: HttpServletRequest,
    ): ResponseEntity<Void> {
        checkAccess(bucket, S3Operation.PUT_OBJECT, objectKey(key))

        val result = storage.putObject(bucket, objectKey(key), request.inputStream, metadataFrom(request))
        return ResponseEntity.ok().eTag(S3Xml.quote(result.etag)).build()
    }

    @GetMapping("/{bucket}/{*key}")
    fun getObject(
        @PathVariable bucket: String,
        @PathVariable key: String,
    ): ResponseEntity<InputStreamResource> {
        checkAccess(bucket, S3Operation.GET_OBJECT, objectKey(key))

        val stored = storage.getObject(bucket, objectKey(key)) ?: throw S3Exception.noSuchKey(objectKey(key))
        return objectHeaders(ResponseEntity.ok(), stored.info)
            .contentLength(stored.info.size)
            .body(InputStreamResource(stored.open()))
    }

    @RequestMapping("/{bucket}/{*key}", method = [RequestMethod.HEAD])
    fun headObject(
        @PathVariable bucket: String,
        @PathVariable key: String,
    ): ResponseEntity<Void> {
        checkAccess(bucket, S3Operation.HEAD_OBJECT, objectKey(key))

        val info = storage.headObject(bucket, objectKey(key)) ?: throw S3Exception.noSuchKey(objectKey(key))
        return objectHeaders(ResponseEntity.ok(), info).contentLength(info.size).build()
    }

    @DeleteMapping("/{bucket}/{*key}", params = ["uploadId"])
    fun abortMultipartUpload(
        @PathVariable bucket: String,
        @PathVariable key: String,
        @RequestParam uploadId: String,
    ): ResponseEntity<Void> {
        checkAccess(bucket, S3Operation.ABORT_MULTIPART_UPLOAD, objectKey(key))

        storage.abortMultipartUpload(bucket, uploadId)
        return ResponseEntity.noContent().build()
    }

    @DeleteMapping("/{bucket}/{*key}")
    fun deleteObject(
        @PathVariable bucket: String,
        @PathVariable key: String,
    ): ResponseEntity<Void> {
        checkAccess(bucket, S3Operation.DELETE_OBJECT, objectKey(key))

        storage.deleteObject(bucket, objectKey(key))
        return ResponseEntity.noContent().build()
    }

    @PostMapping("/{bucket}/{*key}", params = ["uploads"], produces = [MediaType.APPLICATION_XML_VALUE])
    fun createMultipartUpload(
        @PathVariable bucket: String,
        @PathVariable key: String,
        request: HttpServletRequest,
    ): String {
        checkAccess(bucket, S3Operation.CREATE_MULTIPART_UPLOAD, objectKey(key))

        val uploadId = storage.createMultipartUpload(bucket, objectKey(key), metadataFrom(request))
        return S3Xml.toXml(InitiateMultipartUploadResult(bucket, objectKey(key), uploadId))
    }

    @PostMapping("/{bucket}/{*key}", params = ["uploadId"], produces = [MediaType.APPLICATION_XML_VALUE])
    fun completeMultipartUpload(
        @PathVariable bucket: String,
        @PathVariable key: String,
        @RequestParam uploadId: String,
        request: HttpServletRequest,
    ): String {
        checkAccess(bucket, S3Operation.COMPLETE_MULTIPART_UPLOAD, objectKey(key))

        val body = request.inputStream.readBytes().toString(Charsets.UTF_8)
        val parts =
            try {
                S3Xml.fromXml(body, CompleteMultipartUploadRequest::class.java).parts
            } catch (e: Exception) {
                throw S3Exception.invalidRequest("malformed CompleteMultipartUpload body")
            }

        val result = storage.completeMultipartUpload(bucket, uploadId, parts.map { PartRef(it.partNumber, it.etag) })

        return S3Xml.toXml(
            CompleteMultipartUploadResult(
                location = "/$bucket/${objectKey(key)}",
                bucket = bucket,
                key = objectKey(key),
                etag = S3Xml.quote(result.etag),
            ),
        )
    }

    private fun checkAccess(
        bucket: String,
        operation: S3Operation,
        key: String?,
    ) {
        val authentication =
            SecurityContextHolder.getContext().authentication as? S3AuthenticationToken
                ?: throw S3Exception.accessDenied()

        when (accessCallback.checkAccess(authentication.accessKeyId, bucket, operation, key)) {
            S3AccessResult.GRANTED -> {}
            S3AccessResult.DENIED -> throw S3Exception.accessDenied()
            S3AccessResult.NO_SUCH_BUCKET -> throw S3Exception.noSuchBucket(bucket)
        }
    }

    /** `{*key}` captures include the leading slash. */
    private fun objectKey(key: String) = key.removePrefix("/")

    private fun metadataFrom(request: HttpServletRequest) =
        ObjectMetadata(
            contentType = request.getHeader(HttpHeaders.CONTENT_TYPE),
            cacheControl = request.getHeader(HttpHeaders.CACHE_CONTROL),
            contentEncoding = request.getHeader(HttpHeaders.CONTENT_ENCODING),
            userMetadata =
                request
                    .headerNames
                    .asSequence()
                    .map { it.lowercase() }
                    .filter { it.startsWith(USER_METADATA_PREFIX) }
                    .associate { it.removePrefix(USER_METADATA_PREFIX) to request.getHeader(it) },
        )

    private fun objectHeaders(
        builder: ResponseEntity.BodyBuilder,
        info: StoredObjectInfo,
    ): ResponseEntity.BodyBuilder {
        builder
            .eTag(S3Xml.quote(info.etag))
            .lastModified(info.lastModified)
            .header(HttpHeaders.CONTENT_TYPE, info.metadata.contentType ?: MediaType.APPLICATION_OCTET_STREAM_VALUE)
        info.metadata.cacheControl?.let { builder.header(HttpHeaders.CACHE_CONTROL, it) }
        info.metadata.contentEncoding?.let { builder.header(HttpHeaders.CONTENT_ENCODING, it) }
        info.metadata.userMetadata.forEach { (name, value) -> builder.header("$USER_METADATA_PREFIX$name", value) }
        return builder
    }

    companion object {
        private const val USER_METADATA_PREFIX = "x-amz-meta-"
    }
}
