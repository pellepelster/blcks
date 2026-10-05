package de.solidblocks.cloud.backend.artifact.model

import de.solidblocks.cloud.model.artifacts.ArtifactEntity
import java.time.Instant

data class ArtifactResponse(
    val id: String,
    val resourceId: String,
    val service: String,
    val name: String,
    val generation: Int,
    val filename: String,
    val contentType: String?,
    val sizeBytes: Long,
    val sha256: String,
    val created: Instant,
    val referenced: Boolean,
)

fun ArtifactEntity.toResponse(referenced: Boolean) =
    ArtifactResponse(
        id = id.uuid.toString(),
        resourceId = resourceId.id,
        service = service.id.uuid.toString(),
        name = type.artifactName,
        generation = generation,
        filename = filename,
        contentType = contentType,
        sizeBytes = sizeBytes,
        sha256 = sha256,
        created = created,
        referenced = referenced,
    )
