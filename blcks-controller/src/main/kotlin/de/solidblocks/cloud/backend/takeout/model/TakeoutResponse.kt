package de.solidblocks.cloud.backend.takeout.model

import de.solidblocks.cloud.model.status.StatusTone
import de.solidblocks.cloud.model.takeouts.TakeoutEntity
import java.time.Instant

/**
 * A takeout and where it got to. The archive itself is fetched separately; [status] says
 * whether that will work yet.
 */
data class TakeoutResponse(
    val id: String,
    val resourceId: String,
    val deployment: String,
    val service: String,
    val serviceName: String,
    /** `created`, `running`, `finished`, `failed` or `expired`. */
    val status: String,
    val statusTone: StatusTone,
    /** Size of the archive in bytes; null until it is finished. */
    val sizeBytes: Long?,
    /** Hex sha256 of the archive, to verify a completed download against. */
    val sha256: String?,
    val error: String?,
    val created: Instant,
    val started: Instant?,
    val finished: Instant?,
    /** When the archive is deleted; null unless it is downloadable. */
    val expires: Instant?,
)

data class CreateTakeoutRequest(
    val service: String,
)

fun TakeoutEntity.toResponse(expires: Instant?) =
    TakeoutResponse(
        id = id.uuid.toString(),
        resourceId = resourceId.id,
        deployment = deployment.id.uuid.toString(),
        service = service.id.uuid.toString(),
        serviceName = service.name.name,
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
