package de.solidblocks.cloud.model.artifacts

import de.solidblocks.base.entities.ArtifactId
import de.solidblocks.base.entities.ArtifactResourceId
import de.solidblocks.base.entities.Entity
import de.solidblocks.base.entities.EntityId
import de.solidblocks.cloud.model.services.ServiceEntityReference
import java.time.Instant

/**
 * A stored file, and everything about it except its bytes - those live in the blob store,
 * addressed by [type], [scope] and [generation] (see the backend `ArtifactService`), so
 * nothing here locates them by a stored path.
 *
 * A row never changes after it is written: uploading again allocates the next
 * [generation], which is what lets a deployment pin one and keep resolving to the bytes
 * it rolled out.
 */
data class ArtifactEntity(
    override val id: ArtifactId,
    val resourceId: ArtifactResourceId,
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
    val created: Instant,
) : Entity<ArtifactId>
