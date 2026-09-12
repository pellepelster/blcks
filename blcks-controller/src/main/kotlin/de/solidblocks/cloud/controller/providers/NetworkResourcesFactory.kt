package de.solidblocks.cloud.controller.providers

import de.solidblocks.cloud.api.resources.BaseInfrastructureResource
import de.solidblocks.cloud.api.resources.BaseResourceLookup

/**
 * What a provider makes for the private network of one environment, and the subnet a machine of
 * that environment joins.
 *
 * Two halves, because two resource groups read this: the environment's group provisions
 * [resources], and a server's group holds [subnet] alone. The subnet crosses that boundary as a
 * lookup, which resolves by name when the machine is applied - the same way a dns record resolves
 * the machine it points at.
 */
data class NetworkResources(
    val resources: List<BaseInfrastructureResource<*>>,
    val subnet: BaseResourceLookup<*>,
)

/**
 * Where one machine sits in the private network of its environment.
 *
 * [de.solidblocks.cloud.backend.server.ServerService] fills it: the subnet comes from the network
 * factory of the machine's own provider, and [address] was given when the server row was made.
 * Both halves are what blcks wants, and neither is read back from a machine.
 */
data class PrivateNetworkPlacement(
    /**
     * The subnet, as [NetworkResourcesFactory.subnetLookup] gives it. Its concrete type is the one
     * of the provider the machine sits on: both registries are keyed by the same provider type,
     * thus a server factory can rely on that.
     */
    val subnet: BaseResourceLookup<*>,
    val address: String,
)

/**
 * What a provider contributes for the private network the servers of one environment share. Spring
 * collects the implementations; [NetworkResourcesFactoryRegistry] resolves one by provider type.
 *
 * Apart from [ServerResourcesFactory], because the two answer for different resource groups: an
 * environment owns the network, and a server owns the machine on it. A provider whose machines have
 * no network of ours - libvirt domains share the network of the host - has no factory at all, thus
 * the absence is a missing registration and not an empty answer.
 */
interface NetworkResourcesFactory {
    val providerType: String

    /**
     * The network of the environment named [name], which is
     * [de.solidblocks.cloud.model.ModelConstants.environmentResourceName]. [labels] travel with it,
     * because the name is made of resource ids and says nothing at the provider.
     */
    fun create(
        name: String,
        labels: Map<String, String>,
    ): NetworkResources

    /**
     * The subnet of the environment named [name], without building the network. A server's group
     * takes this: the machine must refer to the subnet, and it must not provision it a second time.
     * The lookup is the one [create] reports, thus both point at one subnet.
     */
    fun subnetLookup(name: String): BaseResourceLookup<*>
}
