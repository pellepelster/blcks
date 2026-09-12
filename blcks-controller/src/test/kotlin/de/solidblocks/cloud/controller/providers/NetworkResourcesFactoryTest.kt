package de.solidblocks.cloud.controller.providers

import de.solidblocks.base.entities.ProviderId
import de.solidblocks.base.entities.ProviderName
import de.solidblocks.cloud.controller.providers.hetzner.HetznerNetworkResourcesFactory
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.network.PrivateNetwork
import de.solidblocks.cloud.model.providers.ProviderEntity
import de.solidblocks.provisioner.hetzner.cloud.network.HetznerNetwork
import de.solidblocks.provisioner.hetzner.cloud.network.HetznerSubnet
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

private val LABELS = mapOf("blcks.de/tenant-name" to "acme", "blcks.de/environment-name" to "default")

/**
 * What each provider makes for the private network of an environment. Built without touching the
 * provider - a resource is a description, and the name is all the factory is allowed to know.
 */
class NetworkResourcesFactoryTest {
    private fun provider(type: String) = ProviderEntity(ProviderId(newId()), ProviderName(type), type)

    @Test
    fun `hetzner provisions a network and one subnet for an environment`() {
        val resources = HetznerNetworkResourcesFactory().create("tenant-default", LABELS)

        val network = resources.resources.filterIsInstance<HetznerNetwork>().single()
        network.name shouldBe "tenant-default"
        network.ipRange shouldBe PrivateNetwork.NETWORK
        network.ipRange shouldBe "10.0.0.0/16"
        // the name says nothing to whoever reads it at the provider, so the names travel as labels
        network.labels shouldBe LABELS

        // one subnet, however many machines sit on it
        val subnet = resources.resources.filterIsInstance<HetznerSubnet>().single()
        subnet.subnet shouldBe PrivateNetwork.SUBNET
        subnet.subnet shouldBe "10.0.1.0/24"
        // hetzner addresses a subnet by its range, so the range is the name and it takes no labels
        subnet.network.name shouldBe network.name
    }

    @Test
    fun `the network is not delete protected, so the destroy of the environment removes it`() {
        val network =
            HetznerNetworkResourcesFactory()
                .create("tenant-default", LABELS)
                .resources
                .filterIsInstance<HetznerNetwork>()
                .single()

        network.protected shouldBe false
    }

    @Test
    fun `the subnet a machine joins is the one the environment provisions`() {
        val resources = HetznerNetworkResourcesFactory().create("tenant-default", LABELS)
        val subnet = resources.resources.filterIsInstance<HetznerSubnet>().single()

        // what a server's own group holds: it must refer to the subnet, not provision a second one
        resources.subnet.isLookupFor(subnet) shouldBe true
        HetznerNetworkResourcesFactory().subnetLookup("tenant-default").isLookupFor(subnet) shouldBe true
    }

    @Test
    fun `the registry answers nothing for a provider with no network of ours`() {
        val registry = NetworkResourcesFactoryRegistry(listOf(HetznerNetworkResourcesFactory()))

        registry.forProvider(provider("hetzner-cloud")).shouldNotBeNull()
        // a libvirt domain shares the network of its host, and aws provisions no machines at all
        registry.forProvider(provider("libvirt")).shouldBeNull()
        registry.forProvider(provider("aws")).shouldBeNull()
    }
}
