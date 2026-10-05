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
    val statusTone: StatusTone,
    val health: String,
    val created: Instant,
    val deletionRequested: Instant?,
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
