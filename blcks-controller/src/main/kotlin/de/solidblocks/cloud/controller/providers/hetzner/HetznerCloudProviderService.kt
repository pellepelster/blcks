package de.solidblocks.cloud.controller.providers.hetzner

import de.solidblocks.cloud.backend.provider.ProviderService
import de.solidblocks.cloud.model.providers.ProviderEntity
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.core.secret.SecretService
import org.springframework.stereotype.Service

@Service
class HetznerCloudProviderService(
    private val providerService: ProviderService,
    private val secretService: SecretService,
) {
    fun create(
        name: String,
        apiKey: String,
        permissions: ResourcePermissions,
        description: String? = null,
    ): ProviderEntity {
        val provider = providerService.create(name, PROVIDER_TYPE, permissions, description)
        secretService.create(SecretType.SharedHetznerApiKey, provider.id, apiKey)
        return provider
    }

    companion object {
        const val PROVIDER_TYPE = "hetzner-cloud"
    }
}
