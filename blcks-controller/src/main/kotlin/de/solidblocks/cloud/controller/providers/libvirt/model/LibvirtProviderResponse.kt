package de.solidblocks.cloud.controller.providers.libvirt.model

data class LibvirtProviderResponse(
    val name: String,
    val type: String,
    val description: String?,
)
