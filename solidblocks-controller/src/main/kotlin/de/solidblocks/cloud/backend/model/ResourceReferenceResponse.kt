package de.solidblocks.cloud.backend.model

/**
 * Compact reference to another entity: [id] is the technical uuid, [resourceId]
 * the short resource id (null for entities without one, e.g. domains) and
 * [name] the display name.
 */
data class ResourceReferenceResponse(
    val id: String,
    val resourceId: String?,
    val name: String?,
)
