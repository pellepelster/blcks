package de.solidblocks.cloud.controller.providers.libvirt.model

data class CreateLibvirtProviderRequest(
    val name: String,
    val description: String? = null,
)
