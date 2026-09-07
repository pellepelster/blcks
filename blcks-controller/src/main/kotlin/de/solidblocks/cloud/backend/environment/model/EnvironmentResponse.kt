package de.solidblocks.cloud.backend.environment.model

import de.solidblocks.cloud.model.environments.EnvironmentEntity
import de.solidblocks.cloud.model.environments.EnvironmentStatus
import de.solidblocks.cloud.model.status.StatusTone
import java.time.Instant

data class EnvironmentResponse(
    val id: String,
    val resourceId: String,
    val name: String,
    val publicDefault: Boolean,
    val status: EnvironmentStatus,
    /** The color the console paints [status] in - see [StatusTone]. */
    val statusTone: StatusTone,
    /** `healthy`, `unhealthy` or `unknown`. */
    val health: String,
    val created: Instant,
    /** When the tenant asked to delete it; null while nobody did. */
    val deletionRequested: Instant?,
    /** When the delete was complete; an environment with it set is history. */
    val deleted: Instant?,
)

fun EnvironmentEntity.toResponse() =
    EnvironmentResponse(
        id = id.uuid.toString(),
        resourceId = resourceId.id,
        name = name.name,
        publicDefault = publicDefault,
        status = status.status,
        statusTone = status.status.tone,
        health = health.status.name,
        created = created,
        deletionRequested = deletionRequested,
        deleted = deleted,
    )
