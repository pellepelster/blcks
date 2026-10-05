package de.solidblocks.cloud.controller.providers

import de.solidblocks.cloud.api.resources.BaseInfrastructureResource
import de.solidblocks.cloud.api.resources.BaseResourceLookup

data class NetworkResources(
    val resources: List<BaseInfrastructureResource<*>>,
    val subnet: BaseResourceLookup<*>,
)

data class PrivateNetworkPlacement(
    val subnet: BaseResourceLookup<*>,
    val address: String,
)

interface NetworkResourcesFactory {
    val providerType: String

    fun create(
        name: String,
        labels: Map<String, String>,
    ): NetworkResources

    fun subnetLookup(name: String): BaseResourceLookup<*>
}
