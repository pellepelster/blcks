package de.solidblocks.s3.storage

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.fasterxml.jackson.module.kotlin.readValue
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID
import kotlin.io.path.exists
import kotlin.io.path.isRegularFile
import kotlin.streams.asSequence

/**
 * Stores objects as plain files below [root]. Where a bucket lives below the root is
 * decided by the [resolver] (flat `<root>/<bucket>` by default; an embedding
 * application can nest buckets arbitrarily). Inside a bucket's directory:
 *
 * ```
 * <bucket dir>/data/<key…>        object bytes (keys with / become nested directories)
 * <bucket dir>/meta/<key…>.json   etag and client supplied metadata
 * <bucket dir>/tmp/<uuid>         staging area for atomic writes
 * <bucket dir>/uploads/<id>/      multipart state (meta.json, part-00001…, part-00001.md5)
 * ```
 *
 * Writes stream through an MD5 digest into `tmp` and are moved into place atomically,
 * so readers never observe partial objects. The S3 corner case of `a` and `a/b`
 * coexisting as keys is a non-goal - impossible with this layout.
 */
class FilesystemStorageBackend(
    private val root: Path,
    private val resolver: S3BucketPathResolver = S3BucketPathResolver.FLAT,
) : S3StorageBackend {
    private val mapper: ObjectMapper = jacksonObjectMapper()

    private data class MetaFile(
        val etag: String,
        val contentType: String? = null,
        val cacheControl: String? = null,
        val contentEncoding: String? = null,
        val userMetadata: Map<String, String> = emptyMap(),
    )

    private data class UploadMetaFile(
        val key: String,
        val meta: MetaFile,
    )

    override fun putObject(
        bucket: String,
        key: String,
        content: InputStream,
        metadata: ObjectMetadata,
    ): PutResult {
        val bucketRoot = requireBucket(bucket)
        val dataFile = resolveKey(bucketRoot.resolve(DATA), key)

        val (staged, md5) = stage(bucketRoot, content)
        val etag = md5.toHex()

        writeMeta(
            bucketRoot,
            key,
            MetaFile(etag, metadata.contentType, metadata.cacheControl, metadata.contentEncoding, metadata.userMetadata),
        )
        Files.createDirectories(dataFile.parent)
        Files.move(staged, dataFile, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)

        return PutResult(etag)
    }

    override fun getObject(
        bucket: String,
        key: String,
    ): StoredObject? {
        val info = headObject(bucket, key) ?: return null
        val dataFile = resolveKey(requireBucket(bucket).resolve(DATA), key)
        return StoredObject(info) { Files.newInputStream(dataFile) }
    }

    override fun headObject(
        bucket: String,
        key: String,
    ): StoredObjectInfo? {
        val bucketRoot = requireBucket(bucket)
        val dataFile = resolveKey(bucketRoot.resolve(DATA), key)
        if (!dataFile.isRegularFile()) return null
        return info(bucketRoot, key, dataFile)
    }

    override fun deleteObject(
        bucket: String,
        key: String,
    ) {
        val bucketRoot = requireBucket(bucket)
        val dataRoot = bucketRoot.resolve(DATA)
        val dataFile = resolveKey(dataRoot, key)

        Files.deleteIfExists(dataFile)
        Files.deleteIfExists(metaFile(bucketRoot, key))
        pruneEmptyParents(dataFile.parent, dataRoot)
        pruneEmptyParents(metaFile(bucketRoot, key).parent, bucketRoot.resolve(META))
    }

    override fun listObjects(
        bucket: String,
        prefix: String?,
        delimiter: String?,
        startAfter: String?,
        maxKeys: Int,
    ): ObjectListing {
        val bucketRoot = requireBucket(bucket)
        val dataRoot = bucketRoot.resolve(DATA)

        val keys =
            Files
                .walk(dataRoot)
                .use { stream ->
                    stream
                        .asSequence()
                        .filter { it.isRegularFile() }
                        .map { dataRoot.relativize(it).joinToString("/") }
                        .toList()
                }.sorted()
                .asSequence()
                .filter { prefix == null || it.startsWith(prefix) }
                .filter { startAfter == null || it > startAfter }

        val objects = mutableListOf<StoredObjectInfo>()
        val commonPrefixes = sortedSetOf<String>()
        var truncated = false
        var lastKey: String? = null

        for (key in keys) {
            val rolledUp =
                if (delimiter != null) {
                    val rest = key.substring(prefix?.length ?: 0)
                    val delimiterIndex = rest.indexOf(delimiter)
                    if (delimiterIndex >= 0) (prefix ?: "") + rest.substring(0, delimiterIndex + delimiter.length) else null
                } else {
                    null
                }

            if (rolledUp != null && rolledUp in commonPrefixes) {
                lastKey = key
                continue
            }

            if (objects.size + commonPrefixes.size >= maxKeys) {
                truncated = true
                break
            }

            if (rolledUp != null) {
                commonPrefixes.add(rolledUp)
            } else {
                objects.add(info(bucketRoot, key, resolveKey(dataRoot, key)))
            }
            lastKey = key
        }

        return ObjectListing(
            objects = objects,
            commonPrefixes = commonPrefixes.toList(),
            isTruncated = truncated,
            nextContinuationToken = if (truncated) encodeToken(lastKey!!) else null,
        )
    }

    override fun createMultipartUpload(
        bucket: String,
        key: String,
        metadata: ObjectMetadata,
    ): String {
        val bucketRoot = requireBucket(bucket)
        resolveKey(bucketRoot.resolve(DATA), key)

        val uploadId = UUID.randomUUID().toString()
        val uploadDir = bucketRoot.resolve(UPLOADS).resolve(uploadId)
        Files.createDirectories(uploadDir)
        mapper.writeValue(
            uploadDir.resolve("meta.json").toFile(),
            UploadMetaFile(key, MetaFile("", metadata.contentType, metadata.cacheControl, metadata.contentEncoding, metadata.userMetadata)),
        )
        return uploadId
    }

    override fun uploadPart(
        bucket: String,
        uploadId: String,
        partNumber: Int,
        content: InputStream,
    ): String {
        val bucketRoot = requireBucket(bucket)
        val uploadDir = uploadDir(bucketRoot, uploadId)
        if (partNumber < 1) throw InvalidPartException("part number must be >= 1")

        val (staged, md5) = stage(bucketRoot, content)
        val etag = md5.toHex()
        Files.move(staged, uploadDir.resolve(partFileName(partNumber)), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        Files.writeString(uploadDir.resolve("${partFileName(partNumber)}.md5"), etag)
        return etag
    }

    override fun completeMultipartUpload(
        bucket: String,
        uploadId: String,
        parts: List<PartRef>,
    ): PutResult {
        val bucketRoot = requireBucket(bucket)
        val uploadDir = uploadDir(bucketRoot, uploadId)
        val uploadMeta = mapper.readValue<UploadMetaFile>(uploadDir.resolve("meta.json").toFile())

        if (parts.isEmpty()) throw InvalidPartException("part list must not be empty")
        parts.zipWithNext().forEach { (a, b) ->
            if (b.partNumber <= a.partNumber) throw InvalidPartException("part numbers must be ascending")
        }

        val partDigest = MessageDigest.getInstance("MD5")
        parts.forEach { part ->
            val partFile = uploadDir.resolve(partFileName(part.partNumber))
            val md5File = uploadDir.resolve("${partFileName(part.partNumber)}.md5")
            if (!partFile.isRegularFile()) throw InvalidPartException("part ${part.partNumber} was not uploaded")
            val storedEtag = Files.readString(md5File)
            if (storedEtag != part.etag.trim('"')) throw InvalidPartException("part ${part.partNumber} etag mismatch")
            partDigest.update(storedEtag.hexToBytes())
        }

        val staged = bucketRoot.resolve(TMP).resolve(UUID.randomUUID().toString())
        Files.newOutputStream(staged).use { out ->
            parts.forEach { part ->
                Files.newInputStream(uploadDir.resolve(partFileName(part.partNumber))).use { it.copyTo(out) }
            }
        }
        val etag = "${partDigest.digest().toHex()}-${parts.size}"

        val key = uploadMeta.key
        writeMeta(bucketRoot, key, uploadMeta.meta.copy(etag = etag))
        val dataFile = resolveKey(bucketRoot.resolve(DATA), key)
        Files.createDirectories(dataFile.parent)
        Files.move(staged, dataFile, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        deleteRecursively(uploadDir)

        return PutResult(etag)
    }

    override fun abortMultipartUpload(
        bucket: String,
        uploadId: String,
    ) {
        deleteRecursively(uploadDir(requireBucket(bucket), uploadId))
    }

    override fun listParts(
        bucket: String,
        uploadId: String,
    ): List<PartInfo> {
        val uploadDir = uploadDir(requireBucket(bucket), uploadId)
        return Files
            .list(uploadDir)
            .use { stream ->
                stream
                    .asSequence()
                    .filter { it.fileName.toString().matches(Regex("part-\\d{5}")) }
                    .map {
                        val partNumber =
                            it.fileName
                                .toString()
                                .removePrefix("part-")
                                .toInt()
                        PartInfo(
                            partNumber = partNumber,
                            etag = Files.readString(uploadDir.resolve("${it.fileName}.md5")),
                            size = Files.size(it),
                            lastModified = Files.getLastModifiedTime(it).toInstant(),
                        )
                    }.sortedBy { it.partNumber }
                    .toList()
            }
    }

    private fun stage(
        bucketRoot: Path,
        content: InputStream,
    ): Pair<Path, ByteArray> {
        val staged = bucketRoot.resolve(TMP).resolve(UUID.randomUUID().toString())
        val digest = MessageDigest.getInstance("MD5")
        DigestOutputStream(Files.newOutputStream(staged), digest).use { content.copyTo(it) }
        return staged to digest.digest()
    }

    private fun info(
        bucketRoot: Path,
        key: String,
        dataFile: Path,
    ): StoredObjectInfo {
        val meta = readMeta(bucketRoot, key)
        return StoredObjectInfo(
            key = key,
            etag = meta?.etag ?: "",
            size = Files.size(dataFile),
            lastModified = Files.getLastModifiedTime(dataFile).toInstant(),
            metadata = ObjectMetadata(meta?.contentType, meta?.cacheControl, meta?.contentEncoding, meta?.userMetadata ?: emptyMap()),
        )
    }

    private fun metaFile(
        bucketRoot: Path,
        key: String,
    ) = resolveKey(bucketRoot.resolve(META), key).let { it.resolveSibling("${it.fileName}.json") }

    private fun writeMeta(
        bucketRoot: Path,
        key: String,
        meta: MetaFile,
    ) {
        val file = metaFile(bucketRoot, key)
        Files.createDirectories(file.parent)
        mapper.writeValue(file.toFile(), meta)
    }

    private fun readMeta(
        bucketRoot: Path,
        key: String,
    ): MetaFile? {
        val file = metaFile(bucketRoot, key)
        if (!file.isRegularFile()) return null
        return mapper.readValue(file.toFile())
    }

    override fun deleteBucket(bucket: String) {
        if (!bucket.matches(BUCKET_NAME_REGEX)) {
            return
        }
        // resolve without requireBucket, which would create the directories; an
        // unknown bucket is a no-op, matching the invalid-name case above
        val bucketRoot = resolveBucketDir(bucket) ?: return
        if (Files.exists(bucketRoot)) {
            bucketRoot.toFile().deleteRecursively()
        }
    }

    private fun requireBucket(bucket: String): Path {
        if (!bucket.matches(BUCKET_NAME_REGEX)) throw NoSuchBucketException(bucket)
        val bucketRoot = resolveBucketDir(bucket) ?: throw NoSuchBucketException(bucket)
        listOf(DATA, META, TMP, UPLOADS).forEach { Files.createDirectories(bucketRoot.resolve(it)) }
        return bucketRoot
    }

    /** The bucket's directory per [resolver], confined to [root]; null for an unknown bucket. */
    private fun resolveBucketDir(bucket: String): Path? {
        val relative = resolver.resolve(bucket) ?: return null
        val base = root.normalize()
        val resolved = root.resolve(relative).normalize()
        require(resolved.startsWith(base) && resolved != base) {
            "resolved bucket path '$relative' escapes the storage root"
        }
        return resolved
    }

    private fun uploadDir(
        bucketRoot: Path,
        uploadId: String,
    ): Path {
        if (!uploadId.matches(Regex("[a-f0-9-]{36}"))) throw NoSuchUploadException(uploadId)
        val dir = bucketRoot.resolve(UPLOADS).resolve(uploadId)
        if (!dir.exists()) throw NoSuchUploadException(uploadId)
        return dir
    }

    private fun resolveKey(
        base: Path,
        key: String,
    ): Path {
        if (key.isEmpty() || key.contains('\u0000')) throw InvalidKeyException(key)
        val segments = key.split('/')
        if (segments.any { it.isEmpty() || it == "." || it == ".." }) throw InvalidKeyException(key)
        val resolved = segments.fold(base) { path, segment -> path.resolve(segment) }.normalize()
        if (!resolved.startsWith(base)) throw InvalidKeyException(key)
        return resolved
    }

    private fun pruneEmptyParents(
        from: Path?,
        until: Path,
    ) {
        var current = from
        while (current != null && current != until && current.startsWith(until)) {
            val empty = current.exists() && Files.list(current).use { !it.findAny().isPresent }
            if (!empty) return
            Files.deleteIfExists(current)
            current = current.parent
        }
    }

    private fun deleteRecursively(dir: Path) {
        if (!dir.exists()) return
        Files.walk(dir).use { stream ->
            stream
                .asSequence()
                .toList()
                .asReversed()
                .forEach { Files.deleteIfExists(it) }
        }
    }

    private fun partFileName(partNumber: Int) = "part-%05d".format(partNumber)

    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }

    private fun String.hexToBytes() = chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    companion object {
        private const val DATA = "data"
        private const val META = "meta"
        private const val TMP = "tmp"
        private const val UPLOADS = "uploads"

        private val BUCKET_NAME_REGEX = Regex("[a-z0-9][a-z0-9.-]{1,61}[a-z0-9]")

        fun encodeToken(key: String): String = Base64.getUrlEncoder().withoutPadding().encodeToString(key.toByteArray())

        fun decodeToken(token: String): String? =
            try {
                String(Base64.getUrlDecoder().decode(token))
            } catch (_: IllegalArgumentException) {
                null
            }
    }
}
