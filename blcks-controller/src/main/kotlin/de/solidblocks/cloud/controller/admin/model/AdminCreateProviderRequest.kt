package de.solidblocks.cloud.controller.admin.model

data class AdminCreateProviderRequest(
    val name: String,
    val type: String,
    val description: String? = null,
)
