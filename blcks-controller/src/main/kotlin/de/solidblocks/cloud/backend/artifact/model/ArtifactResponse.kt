package de.solidblocks.cloud.backend.artifact.model

import de.solidblocks.cloud.model.artifacts.ArtifactEntity
import java.time.Instant

/**
 * One stored generation of a service's artifact. The bytes are fetched separately; everything
 * here is what the console shows about them.
 */
data class ArtifactResponse(
    val id: String,
    val resourceId: String,
    val service: String,
    /** The `ArtifactType` name the generations are filed under, e.g. `application-jar`. */
    val name: String,
    val generation: Int,
    val filename: String,
    val contentType: String?,
    val sizeBytes: Long,
    /** Hex sha256 of the stored bytes, to verify a download against. */
    val sha256: String,
    val created: Instant,
    /**
     * Whether a configuration version of the service references this generation, which is what
     * stops it being deleted. Every saved version keeps its generation alive, so a generation the
     * editor was ever saved with stays referenced.
     */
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
