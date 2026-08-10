package de.solidblocks.cloud.backend.admin.model

data class AdminTenantResponse(
    val name: String,
    val resourceId: String,
    val status: String,
    val health: String,
)
