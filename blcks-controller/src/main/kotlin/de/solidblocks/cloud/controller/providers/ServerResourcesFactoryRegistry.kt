package de.solidblocks.cloud.controller.providers

import de.solidblocks.cloud.model.providers.ProviderEntity
import org.springframework.stereotype.Component

/** The [ServerResourcesFactory] for a provider, by its type; spring collects the implementations. */
@Component
class ServerResourcesFactoryRegistry(
    factories: List<ServerResourcesFactory>,
) {
    private val byType = factories.associateBy { it.providerType }

    fun byType(providerType: String) = byType[providerType]

    fun forProvider(provider: ProviderEntity) =
        byType(provider.type)
            ?: throw IllegalStateException("provider '${provider.name.name}' has type '${provider.type}', which provisions no servers")
}
