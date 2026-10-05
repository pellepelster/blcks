package de.solidblocks.cloud.controller.providers

import de.solidblocks.cloud.model.providers.ProviderEntity
import org.springframework.stereotype.Component

@Component
class NetworkResourcesFactoryRegistry(
    factories: List<NetworkResourcesFactory>,
) {
    private val byType = factories.associateBy { it.providerType }

    fun byType(providerType: String) = byType[providerType]

    fun forProvider(provider: ProviderEntity) = byType(provider.type)
}
