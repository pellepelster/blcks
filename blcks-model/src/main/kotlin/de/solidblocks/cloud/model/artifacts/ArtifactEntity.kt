package de.solidblocks.cloud.model.artifacts

import de.solidblocks.base.entities.ArtifactId
import de.solidblocks.base.entities.ArtifactName
import de.solidblocks.base.entities.ArtifactResourceId
import de.solidblocks.base.entities.EntityId
import de.solidblocks.base.entities.NamedResourceEntity
import de.solidblocks.cloud.model.references.ServiceEntityReference
import java.time.Instant

/**
 * A stored file, and everything about it except its bytes. Those live in the blob store, addressed
 * by [type], [scope] and [generation] (see the backend `ArtifactService`), so no stored path
 * locates them.
 *
 * A row never changes after it is written: uploading again allocates the next [generation], so a
 * deployment can pin one and keep resolving to the bytes it was made with. The one exception is
 * [inspection], a fact about those bytes, filled once for a row stored before it was recorded.
 */
data class ArtifactEntity(
    override val id: ArtifactId,
    override val resourceId: ArtifactResourceId,
    val type: ArtifactType<*>,
    val scope: EntityId,
    /** The scope entity resolved, carried because the blob path is built from its tenant. */
    val service: ServiceEntityReference,
    val generation: Int,
    val filename: String,
    val contentType: String?,
    val sizeBytes: Long,
    /** Hex sha256 of the stored bytes, computed while streaming the upload in. */
    val sha256: String,
    /**
     * What the bytes are, read once when they were stored. Null for a row stored before the
     * inspection was recorded; a reader detects it from the bytes and records it then.
     */
    val inspection: ArtifactInspection?,
    val created: Instant,
) : NamedResourceEntity<ArtifactId, ArtifactResourceId, ArtifactName> {
    /**
     * The type's name, which is what the `artifacts.name` column holds - derived rather than
     * stored twice, since [type] was resolved from that very column.
     */
    override val name get() = ArtifactName(type.artifactName)

    override fun logText() = "artifact '${name.name}'"
}
