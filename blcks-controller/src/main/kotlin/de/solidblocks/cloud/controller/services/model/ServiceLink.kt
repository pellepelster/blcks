package de.solidblocks.cloud.controller.services.model

import java.util.UUID

/**
 * One link as a service type's update endpoint takes it: the target service and the variable
 * groups it should hand over. Every type that links carries the same shape, so it lives beside
 * the type endpoints rather than inside one of them.
 */
data class ServiceLinkRequest(
    val service: UUID,
    val groups: List<String>,
)

/** One link as a service type's response shows it - the target's id, as the frontend references an entity. */
data class ServiceLinkResponse(
    val service: String,
    val groups: List<String>,
)
