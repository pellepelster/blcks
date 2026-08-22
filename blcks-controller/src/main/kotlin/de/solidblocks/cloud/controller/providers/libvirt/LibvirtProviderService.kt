package de.solidblocks.cloud.controller.providers.libvirt

import de.solidblocks.cloud.backend.provider.ProviderService
import de.solidblocks.cloud.model.providers.ProviderEntity
import de.solidblocks.cloud.model.resources.ResourcePermissions
import org.springframework.stereotype.Service

/**
 * Registers the local libvirt host as a provider. Unlike a cloud provider there is nothing to
 * authenticate with - the controller talks to the local libvirt socket - so this stores no secret
 * and [ProviderCredentialsService][de.solidblocks.cloud.controller.providers.ProviderCredentialsService]
 * resolves no credentials for it.
 */
@Service
class LibvirtProviderService(
    private val providerService: ProviderService,
) {
    fun create(
        name: String,
        permissions: ResourcePermissions,
    ): ProviderEntity = providerService.create(name, PROVIDER_TYPE, permissions)

    companion object {
        const val PROVIDER_TYPE = "libvirt"
    }
}
