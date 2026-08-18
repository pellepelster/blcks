package de.solidblocks.cloud.backend.takeout.model

import de.solidblocks.cloud.model.status.StatusTone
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
    /** Why it failed, when it did. */
    val error: String?,
    val created: Instant,
    val started: Instant?,
    val finished: Instant?,
    /** When the archive is deleted; null unless it is downloadable. */
    val expires: Instant?,
)

/** Requests a takeout of what the service currently has deployed. */
data class CreateTakeoutRequest(
    val service: String,
)
