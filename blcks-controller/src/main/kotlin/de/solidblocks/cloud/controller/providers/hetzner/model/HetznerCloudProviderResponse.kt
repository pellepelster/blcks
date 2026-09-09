package de.solidblocks.cloud.controller.providers.hetzner.model

data class HetznerCloudProviderResponse(
    val name: String,
    val type: String,
    /** What the console shows next to the name, or null when the provider has none. */
    val description: String?,
)
