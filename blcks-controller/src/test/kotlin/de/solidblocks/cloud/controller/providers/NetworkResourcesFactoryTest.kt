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

class NetworkResourcesFactoryTest {
    private fun provider(type: String) = ProviderEntity(ProviderId(newId()), ProviderName(type), type)

    @Test
    fun `hetzner provisions a network and one subnet for an environment`() {
        val resources = HetznerNetworkResourcesFactory().create("tenant-default", LABELS)

        val network = resources.resources.filterIsInstance<HetznerNetwork>().single()
        network.name shouldBe "tenant-default"
        network.ipRange shouldBe PrivateNetwork.NETWORK
        network.ipRange shouldBe "10.0.0.0/16"
        network.labels shouldBe LABELS

        val subnet = resources.resources.filterIsInstance<HetznerSubnet>().single()
        subnet.subnet shouldBe PrivateNetwork.SUBNET
        subnet.subnet shouldBe "10.0.1.0/24"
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

        resources.subnet.isLookupFor(subnet) shouldBe true
        HetznerNetworkResourcesFactory().subnetLookup("tenant-default").isLookupFor(subnet) shouldBe true
    }

    @Test
    fun `the registry answers nothing for a provider with no network of ours`() {
        val registry = NetworkResourcesFactoryRegistry(listOf(HetznerNetworkResourcesFactory()))

        registry.forProvider(provider("hetzner-cloud")).shouldNotBeNull()
        registry.forProvider(provider("libvirt")).shouldBeNull()
        registry.forProvider(provider("aws")).shouldBeNull()
    }
}
