package de.solidblocks.cloud.backend.model

data class NamedResourceReferenceResponse(
    val id: String,
    val resourceId: String?,
    val name: String?,
)

data class ResourceReferenceResponse(
    val id: String,
    val resourceId: String?,
)
