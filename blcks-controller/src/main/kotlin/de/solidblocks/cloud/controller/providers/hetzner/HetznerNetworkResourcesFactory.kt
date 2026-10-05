package de.solidblocks.cloud.controller.providers.hetzner

import de.solidblocks.cloud.controller.providers.NetworkResources
import de.solidblocks.cloud.controller.providers.NetworkResourcesFactory
import de.solidblocks.cloud.model.network.PrivateNetwork
import de.solidblocks.provisioner.hetzner.cloud.network.HetznerNetwork
import de.solidblocks.provisioner.hetzner.cloud.network.HetznerNetworkLookup
import de.solidblocks.provisioner.hetzner.cloud.network.HetznerSubnet
import de.solidblocks.provisioner.hetzner.cloud.network.HetznerSubnetLookup
import org.springframework.stereotype.Component

@Component
class HetznerNetworkResourcesFactory : NetworkResourcesFactory {
    override val providerType = HetznerCloudProviderService.PROVIDER_TYPE

    override fun create(
        name: String,
        labels: Map<String, String>,
    ): NetworkResources {
        val network = HetznerNetwork(name, PrivateNetwork.NETWORK, labels, protected = false)
        val subnet = HetznerSubnet(PrivateNetwork.SUBNET, network.asLookup())

        return NetworkResources(listOf(network, subnet), subnet.asLookup())
    }

    override fun subnetLookup(name: String) = HetznerSubnetLookup(PrivateNetwork.SUBNET, HetznerNetworkLookup(name))
}
