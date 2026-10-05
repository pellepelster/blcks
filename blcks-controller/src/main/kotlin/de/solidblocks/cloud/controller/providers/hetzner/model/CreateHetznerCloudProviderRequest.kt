package de.solidblocks.cloud.controller.providers.hetzner.model

data class CreateHetznerCloudProviderRequest(
    val name: String,
    val apiKey: String,
    val description: String? = null,
)
