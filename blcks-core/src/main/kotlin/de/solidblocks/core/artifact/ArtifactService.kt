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

private data class StoredContent(
    val sizeBytes: Long,
    val sha256: String,
)

open class ArtifactService(
    private val repository: ArtifactsRepository,
    private val storage: BinaryStorage,
) {
    private val logger = KotlinLogging.logger {}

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

    open fun open(artifact: ArtifactEntity): InputStream? = storage.open(blobPath(artifact))

    open fun recordInspection(
        artifact: ArtifactEntity,
        inspection: ArtifactInspection,
    ): Boolean = repository.recordInspection(artifact.id, inspection)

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

    open fun isReferenced(artifact: ArtifactEntity) = repository.isReferenced(artifact.id)

    open fun referencedArtifacts(service: ServiceId) = repository.referencedArtifacts(service)

    @Transactional
    open fun delete(artifact: ArtifactEntity): Boolean {
        if (!repository.delete(artifact.id)) return false
        storage.delete(blobPath(artifact))
        return true
    }

    private fun <ID : EntityId> pruneHistory(
        type: ArtifactType<ID>,
        scope: ID,
        keep: ArtifactId,
        permissions: ResourcePermissions,
    ) = repository
        .list(type, scope, permissions)
        .filter { it.id != keep && !repository.isReferenced(it.id) }
        .forEach { delete(it) }

    private fun blobPath(artifact: ArtifactEntity): BlobPath =
        BlobPath(
            artifact.service.resourceGroup.tenant.resourceId,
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
