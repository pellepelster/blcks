package de.solidblocks.cloud.controller.providers.libvirt.model

data class CreateLibvirtProviderRequest(
    val name: String,
    /** Optional prose the console shows next to the name; blank is stored as none. */
    val description: String? = null,
)
