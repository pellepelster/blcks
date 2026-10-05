package de.solidblocks.cloud.controller.providers.hetzner.model

data class HetznerCloudProviderResponse(
    val name: String,
    val type: String,
    val description: String?,
)
