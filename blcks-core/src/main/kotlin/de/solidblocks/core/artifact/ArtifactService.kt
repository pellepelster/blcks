package de.solidblocks.core.artifact

import de.solidblocks.base.StorageConstants
import de.solidblocks.base.entities.ArtifactId
import de.solidblocks.base.entities.EntityId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.cloud.model.artifacts.ArtifactEntity
import de.solidblocks.cloud.model.artifacts.ArtifactInspection
import de.solidblocks.cloud.model.artifacts.ArtifactType
import de.solidblocks.cloud.model.artifacts.ArtifactsRepository
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.storage.BinaryStorage
import de.solidblocks.storage.BlobPath
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.transaction.annotation.Transactional
import java.io.InputStream
import java.security.DigestInputStream
import java.security.MessageDigest
import java.nio.file.Path as FilePath

/** What a stored blob turned out to be, once it had been streamed through. */
private data class StoredContent(
    val sizeBytes: Long,
    val sha256: String,
)

/**
 * Files belonging to an entity: the rows in [ArtifactsRepository] and the bytes in [BinaryStorage],
 * kept in step. The only code that addresses an artifact's blob.
 *
 * The address is derived - `<scope>/artifacts/<name>/<generation>/<filename>` under the owning
 * tenant - so no path is stored in the database. A generation is allocated once, so a blob is never
 * overwritten: uploading `app.jar` twice writes two blobs, and a deployment keeps the one it pinned.
 */
open class ArtifactService(
    private val repository: ArtifactsRepository,
    private val storage: BinaryStorage,
) {
    private val logger = KotlinLogging.logger {}

    /**
     * Stores [open]'s content as the next generation of [type] for [scope].
     *
     * [open] is opened three times: once for [inspect] to read what the content is, once to size
     * and digest it, once to write it. The generation is known only after the row is inserted, and
     * the row needs all of that, so reading again is cheaper than buffering. Callers hand over a
     * re-openable source, never a live socket.
     *
     * [inspect] runs first, before anything is written. It refuses the content by throwing
     * [IllegalArgumentException], and returns null when it has nothing to record. What it returns
     * is kept on the row, so no later reader opens the blob to find out what it holds.
     *
     * Transactional, and the blob is written before the commit, so a row never points at bytes that
     * are not there. Bytes with no row are harmless, because nothing can address them.
     */
    @Transactional
    open fun <ID : EntityId> store(
        type: ArtifactType<ID>,
        scope: ID,
        filename: String,
        contentType: String?,
        permissions: ResourcePermissions,
        inspect: (InputStream) -> ArtifactInspection? = { null },
        open: () -> InputStream,
    ): ArtifactEntity {
        val name = sanitizeFilename(filename)
        val inspection = open().use { inspect(it) }
        val content = open().use { measure(it) }

        val artifact =
            repository.create(
                type,
                scope,
                filename = name,
                contentType = contentType,
                sizeBytes = content.sizeBytes,
                sha256 = content.sha256,
                inspection = inspection,
                permissions = permissions,
            )

        open().use { storage.write(blobPath(artifact), it) }
        logger.info {
            "stored ${type.artifactName} generation ${artifact.generation} for ${scope.uuid} ($name, ${content.sizeBytes} bytes)"
        }

        if (!type.retainsHistory) {
            pruneHistory(type, scope, keep = artifact.id, permissions)
        }

        return artifact
    }

    /** The blob's content, or null when the artifact has no bytes on this storage. */
    open fun open(artifact: ArtifactEntity): InputStream? = storage.open(blobPath(artifact))

    /**
     * Keeps what a reader found on a row stored before inspections were recorded, so the next
     * reader finds it on the row. A row that has one is left alone; see
     * [ArtifactsRepository.recordInspection].
     */
    open fun recordInspection(
        artifact: ArtifactEntity,
        inspection: ArtifactInspection,
    ): Boolean = repository.recordInspection(artifact.id, inspection)

    /**
     * At most [length] bytes of the artifact from [offset], for a resumed download. Clamped to the
     * stored bytes (see [BinaryStorage.openRange]).
     */
    open fun openRange(
        artifact: ArtifactEntity,
        offset: Long,
        length: Long,
    ): InputStream? = storage.openRange(blobPath(artifact), offset, length)

    open fun <ID : EntityId> latest(
        type: ArtifactType<ID>,
        scope: ID,
        permissions: ResourcePermissions,
    ) = repository.latest(type, scope, permissions)

    open fun <ID : EntityId> list(
        type: ArtifactType<ID>,
        scope: ID,
        permissions: ResourcePermissions,
    ) = repository.list(type, scope, permissions)

    /** One page of the generations of [type] for [scope], newest first. */
    open fun <ID : EntityId> page(
        type: ArtifactType<ID>,
        scope: ID,
        permissions: ResourcePermissions,
        page: Int,
        pageSize: Int,
    ) = repository.page(type, scope, permissions, page, pageSize)

    open fun get(
        id: ArtifactId,
        permissions: ResourcePermissions,
    ) = repository.get(id, permissions)

    /** Whether a configuration version references [artifact], which stops it being deleted. */
    open fun isReferenced(artifact: ArtifactEntity) = repository.isReferenced(artifact.id)

    /** Every artifact of [service] some configuration version references, in one query. */
    open fun referencedArtifacts(service: ServiceId) = repository.referencedArtifacts(service)

    /**
     * Removes the artifact and its blob; refused while a configuration version references it. The
     * row goes first, so a failure between the two leaves bytes nothing can address, which the
     * tenant wipe collects.
     */
    @Transactional
    open fun delete(artifact: ArtifactEntity): Boolean {
        if (!repository.delete(artifact.id)) return false
        storage.delete(blobPath(artifact))
        return true
    }

    /** Drops every generation but [keep] that no configuration version references. */
    private fun <ID : EntityId> pruneHistory(
        type: ArtifactType<ID>,
        scope: ID,
        keep: ArtifactId,
        permissions: ResourcePermissions,
    ) = repository
        .list(type, scope, permissions)
        .filter { it.id != keep && !repository.isReferenced(it.id) }
        .forEach { delete(it) }

    /**
     * `<tenant>/services/<service>/artifacts/<name>/<generation>/<filename>`. The generation makes
     * the address unique; the filename is last, so a download shows what was uploaded.
     */
    private fun blobPath(artifact: ArtifactEntity): BlobPath =
        BlobPath(
            artifact.service.resourceGroup.tenant.resourceId,
            // only services scope an artifact today; a second scope resolves its own
            // resource id here, and BlobPath maps it to its own directory
            listOf(artifact.service.resourceId),
            listOf(
                StorageConstants.ARTIFACTS_DIRECTORY,
                artifact.type.artifactName,
                artifact.generation.toString(),
                artifact.filename,
            ),
        )

    private fun measure(content: InputStream): StoredContent {
        val digest = MessageDigest.getInstance("SHA-256")
        var size = 0L

        DigestInputStream(content, digest).use { stream ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val read = stream.read(buffer)
                if (read == -1) break
                size += read
            }
        }

        return StoredContent(size, digest.digest().joinToString("") { "%02x".format(it) })
    }

    /**
     * Browsers send what the user picked, which may carry a directory part. Reduced to a bare name,
     * and [BlobPath] rejects the rest, so a traversal fails here.
     */
    private fun sanitizeFilename(filename: String): String {
        val name =
            FilePath
                .of(filename.replace('\\', '/'))
                .fileName
                ?.toString()
                .orEmpty()
        BlobPath.requireValidSegment(name)
        return name
    }
}
