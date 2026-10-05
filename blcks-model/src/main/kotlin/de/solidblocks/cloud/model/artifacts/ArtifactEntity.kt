package de.solidblocks.cloud.model.artifacts

import de.solidblocks.base.entities.ArtifactId
import de.solidblocks.base.entities.ArtifactName
import de.solidblocks.base.entities.ArtifactResourceId
import de.solidblocks.base.entities.EntityId
import de.solidblocks.base.entities.NamedResourceEntity
import de.solidblocks.cloud.model.references.ServiceEntityReference
import java.time.Instant

data class ArtifactEntity(
    override val id: ArtifactId,
    override val resourceId: ArtifactResourceId,
    val type: ArtifactType<*>,
    val scope: EntityId,
    val service: ServiceEntityReference,
    val generation: Int,
    val filename: String,
    val contentType: String?,
    val sizeBytes: Long,
    val sha256: String,
    val inspection: ArtifactInspection?,
    val created: Instant,
) : NamedResourceEntity<ArtifactId, ArtifactResourceId, ArtifactName> {
    override val name get() = ArtifactName(type.artifactName)

    override fun logText() = "artifact '${name.name}'"
}
