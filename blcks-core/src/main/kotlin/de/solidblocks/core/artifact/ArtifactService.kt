package de.solidblocks.core.artifact

import de.solidblocks.base.entities.ArtifactId
import de.solidblocks.base.entities.EntityId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.artifacts.ArtifactEntity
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
 * Files belonging to an entity: the row inventory in [ArtifactsRepository] and the bytes in
 * [BinaryStorage], kept in step. The only code that addresses an artifact's blob.
 *
 * The blob's address is derived - `<scope>/artifacts/<name>/<generation>/<filename>` under the
 * owning tenant - so no path is ever stored in the database, and because a generation is only
 * ever allocated once, a blob is never overwritten: uploading `app.jar` twice writes two
 * blobs, and a deployment that pinned the first keeps resolving to the bytes it rolled out.
 */
open class ArtifactService(
    private val repository: ArtifactsRepository,
    private val storage: BinaryStorage,
) {
    private val logger = KotlinLogging.logger {}

    /**
     * Stores [open]'s content as the next generation of [type] for [scope].
     *
     * [open] is opened twice: once to size and digest the content, once to write it. The
     * generation is only known after the row is inserted, and the row needs the size and
     * digest, so one of the two has to go first - and reading the source twice is cheaper
     * than either buffering it or writing the blob somewhere it would have to be moved
     * from afterwards. Callers hand over a re-openable source (an uploaded file Spring has
     * already spooled to disk, a temp file), never a live socket.
     *
     * Transactional, and the blob is written before the commit: a failed write rolls the row
     * back, so a row never survives pointing at bytes that are not there. The reverse - bytes
     * with no row, if the commit itself fails - is harmless, since nothing can address them.
     */
    @Transactional
    open fun <ID : EntityId> store(
        type: ArtifactType<ID>,
        scope: ID,
        filename: String,
        contentType: String?,
        permissions: ResourcePermissions,
        open: () -> InputStream,
    ): ArtifactEntity {
        val name = sanitizeFilename(filename)
        val content = open().use { measure(it) }

        val artifact =
            repository.create(
                type,
                scope,
                filename = name,
                contentType = contentType,
                sizeBytes = content.sizeBytes,
                sha256 = content.sha256,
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
     * At most [length] bytes of the artifact from [offset], for a download being resumed. The
     * range is clamped to the stored bytes (see [BinaryStorage.openRange]).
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

    open fun get(
        id: ArtifactId,
        permissions: ResourcePermissions,
    ) = repository.get(id, permissions)

    /**
     * Whether a configuration version of the owning service references [artifact], which is what
     * stops it being deleted.
     */
    open fun isReferenced(artifact: ArtifactEntity) = repository.isReferenced(artifact.id)

    /** Every artifact of [service] some configuration version references, in one query. */
    open fun referencedArtifacts(service: ServiceId) = repository.referencedArtifacts(service)

    /**
     * Removes the artifact and its blob; refused while a configuration version references it. The
     * row goes first: a failure between the two leaves bytes nothing can address, which the tenant
     * wipe collects, whereas the other order would leave a row pointing at nothing.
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
     * `<tenant>/services/<service>/artifacts/<name>/<generation>/<filename>`. The generation
     * is what makes the address unique; the filename is the last segment so a download and a
     * directory listing both show what was uploaded.
     */
    private fun blobPath(artifact: ArtifactEntity): BlobPath =
        BlobPath(
            artifact.service.resourceGroup.tenant.resourceId,
            // only services scope an artifact today; a second scope resolves its own
            // resource id here, and BlobPath maps it to its own directory
            listOf(artifact.service.resourceId),
            listOf(
                ModelConstants.ARTIFACTS_DIRECTORY,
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
     * Browsers send what the user picked, which may carry a directory part on some clients.
     * Reduce it to a bare name and let [BlobPath] reject what it will not carry, so a
     * traversal attempt fails here rather than escaping the tenant's directory.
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
