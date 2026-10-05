package de.solidblocks.cloud.backend.takeout.model

import de.solidblocks.cloud.model.status.StatusTone
import de.solidblocks.cloud.model.takeouts.TakeoutEntity
import java.time.Instant
import java.util.UUID

data class TakeoutResponse(
    val id: String,
    val resourceId: String,
    val deployment: String,
    val service: String,
    val serviceName: String,
    val environment: String,
    val environmentName: String,
    val status: String,
    val statusTone: StatusTone,
    val sizeBytes: Long?,
    val sha256: String?,
    val error: String?,
    val created: Instant,
    val started: Instant?,
    val finished: Instant?,
    val expires: Instant?,
)

data class CreateTakeoutRequest(
    val service: UUID? = null,
    val deployment: UUID? = null,
    val environment: String? = null,
)

fun TakeoutEntity.toResponse(expires: Instant?) =
    TakeoutResponse(
        id = id.uuid.toString(),
        resourceId = resourceId.id,
        deployment = deployment.id.uuid.toString(),
        service = service.id.uuid.toString(),
        serviceName = service.name.name,
        environment = environment.id.uuid.toString(),
        environmentName = environment.name.name,
        status = status.status.name,
        statusTone = status.status.tone,
        sizeBytes = sizeBytes,
        sha256 = sha256,
        error = error,
        created = created,
        started = started,
        finished = finished,
        expires = expires,
    )
