package de.solidblocks.cloud.controller.providers

import de.solidblocks.cloud.model.providers.ProviderEntity
import org.springframework.stereotype.Component

/**
 * The [NetworkResourcesFactory] for a provider, by its type; spring collects the implementations.
 *
 * A miss answers null, unlike [ServerResourcesFactoryRegistry.forProvider], which throws: an
 * environment asks this for each provider its servers sit on, and a provider with no network of
 * ours is a usual answer of none and not a fault in the configuration.
 */
@Component
class NetworkResourcesFactoryRegistry(
    factories: List<NetworkResourcesFactory>,
) {
    private val byType = factories.associateBy { it.providerType }

    fun byType(providerType: String) = byType[providerType]

    /** Null when the provider has no private network of ours; a libvirt domain has none. */
    fun forProvider(provider: ProviderEntity) = byType(provider.type)
}
