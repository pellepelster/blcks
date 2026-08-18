package de.solidblocks.cloud.backend.service.model

import de.solidblocks.cloud.model.services.ServiceStatus
import de.solidblocks.cloud.model.status.StatusTone
import java.time.Instant

/**
 * Generic service representation with the promoted attributes: [id], [name], [type], [status] and
 * [health]. Configuration attributes travel through the type-specific responses (e.g. the pages
 * `PageResponse`), which are also what the editors read and write.
 */
data class ServiceResponse(
    val id: String,
    val name: String,
    val type: String,
    val status: ServiceStatus,
    /** The color the console paints [status] in - see [StatusTone]. */
    val statusTone: StatusTone,
    val health: String,
    val created: Instant,
    val updated: Instant?,
)
