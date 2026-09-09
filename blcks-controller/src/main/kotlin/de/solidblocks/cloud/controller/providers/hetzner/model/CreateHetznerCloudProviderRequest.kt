package de.solidblocks.cloud.controller.providers.hetzner.model

data class CreateHetznerCloudProviderRequest(
    val name: String,
    val apiKey: String,
    /** Optional prose the console shows next to the name; blank is stored as none. */
    val description: String? = null,
)
