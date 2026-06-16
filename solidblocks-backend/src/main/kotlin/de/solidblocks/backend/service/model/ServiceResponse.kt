package de.solidblocks.backend.service.model

data class ServiceResponse(
    val id: String,
    val name: String,
    val type: String,
    val configuration: Map<String, Any> = emptyMap(),
)
