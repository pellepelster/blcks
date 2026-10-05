package de.solidblocks.cloud.controller.providers.libvirt

import de.solidblocks.cloud.backend.provider.ProviderService
import de.solidblocks.cloud.model.providers.ProviderEntity
import de.solidblocks.cloud.model.resources.ResourcePermissions
import org.springframework.stereotype.Service

@Service
class LibvirtProviderService(
    private val providerService: ProviderService,
) {
    fun create(
        name: String,
        permissions: ResourcePermissions,
        description: String? = null,
    ): ProviderEntity = providerService.create(name, PROVIDER_TYPE, permissions, description)

    companion object {
        const val PROVIDER_TYPE = "libvirt"
    }
}
