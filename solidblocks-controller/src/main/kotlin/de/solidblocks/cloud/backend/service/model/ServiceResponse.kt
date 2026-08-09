package de.solidblocks.cloud.backend.service.model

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
    val status: String,
    val health: String,
    val created: Instant,
    val updated: Instant?,
)
