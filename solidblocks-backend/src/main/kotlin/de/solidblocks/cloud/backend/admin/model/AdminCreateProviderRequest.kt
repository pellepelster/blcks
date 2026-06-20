package de.solidblocks.cloud.backend.admin.model

data class AdminCreateProviderRequest(
    val name: String,
    val type: String,
)
