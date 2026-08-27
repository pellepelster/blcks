package de.solidblocks.cloud.backend.model

import de.solidblocks.cloud.model.references.NamedResourceEntityReference
import de.solidblocks.cloud.model.references.ResourceEntityReference

data class NamedResourceReferenceResponse(
    val id: String,
    val resourceId: String?,
    val name: String?,
)

data class ResourceReferenceResponse(
    val id: String,
    val resourceId: String?,
)

fun NamedResourceEntityReference<*, *, *>.toResponse() =
    NamedResourceReferenceResponse(id = id.uuid.toString(), resourceId = resourceId.id, name = name.name)

fun ResourceEntityReference<*, *>.toResponse() = ResourceReferenceResponse(id = id.uuid.toString(), resourceId = resourceId.id)
