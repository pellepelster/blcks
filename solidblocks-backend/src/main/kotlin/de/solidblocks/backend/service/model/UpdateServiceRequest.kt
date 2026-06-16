package de.solidblocks.backend.service.model

data class UpdateServiceRequest(
    val name: String,
    val configuration: Map<String, Any> = emptyMap(),
)
