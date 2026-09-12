package de.solidblocks.cloud.controller.providers.hetzner

import de.solidblocks.cloud.controller.providers.NetworkResources
import de.solidblocks.cloud.controller.providers.NetworkResourcesFactory
import de.solidblocks.cloud.model.network.PrivateNetwork
import de.solidblocks.provisioner.hetzner.cloud.network.HetznerNetwork
import de.solidblocks.provisioner.hetzner.cloud.network.HetznerNetworkLookup
import de.solidblocks.provisioner.hetzner.cloud.network.HetznerSubnet
import de.solidblocks.provisioner.hetzner.cloud.network.HetznerSubnetLookup
import org.springframework.stereotype.Component

/**
 * The network the hetzner machines of one environment share, and its one subnet.
 *
 * The network carries the name of the environment and its labels. The subnet carries neither:
 * hetzner addresses a subnet by its range, thus the range is the name. Both ranges come from
 * [PrivateNetwork], which is also where the address of a machine is given out, thus a machine
 * always gets an address inside the subnet it joins.
 *
 * One subnet, and not one for each machine: hetzner gives a machine an address inside a subnet, and
 * a subnet holds far more machines than an environment is permitted.
 */
@Component
class HetznerNetworkResourcesFactory : NetworkResourcesFactory {
    override val providerType = HetznerCloudProviderService.PROVIDER_TYPE

    override fun create(
        name: String,
        labels: Map<String, String>,
    ): NetworkResources {
        // Not delete protected: blcks made this network, and the destroy of the environment has to
        // remove it. Protection would only refuse that destroy and hold the environment open.
        val network = HetznerNetwork(name, PrivateNetwork.NETWORK, labels, protected = false)
        val subnet = HetznerSubnet(PrivateNetwork.SUBNET, network.asLookup())

        return NetworkResources(listOf(network, subnet), subnet.asLookup())
    }

    override fun subnetLookup(name: String) = HetznerSubnetLookup(PrivateNetwork.SUBNET, HetznerNetworkLookup(name))
}
