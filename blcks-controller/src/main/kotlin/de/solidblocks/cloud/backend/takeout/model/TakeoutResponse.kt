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
    /** The environment the exported deployment runs in, and the name to show for it. */
    val environment: String,
    val environmentName: String,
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

/**
 * What to export: exactly one of the two. [service] exports the newest deployment the
 * service has, [deployment] exports that one rollout - a service page names an
 * environment and hands over the deployment running there, while a deployment page names
 * itself.
 */
data class CreateTakeoutRequest(
    val service: String? = null,
    val deployment: String? = null,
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
