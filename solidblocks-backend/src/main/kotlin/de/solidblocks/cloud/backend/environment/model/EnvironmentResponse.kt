package de.solidblocks.cloud.backend.environment.model

data class EnvironmentResponse(
    val id: String,
    val resourceId: String,
    val name: String,
    val publicDefault: Boolean,
)
