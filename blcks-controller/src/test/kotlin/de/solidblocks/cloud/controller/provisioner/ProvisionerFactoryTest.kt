package de.solidblocks.cloud.controller.provisioner

import de.solidblocks.provisioner.hetzner.cloud.server.HetznerServer
import de.solidblocks.provisioner.hetzner.cloud.server.HetznerServerProvisioner
import de.solidblocks.provisioner.hetzner.cloud.volume.HetznerVolume
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class ProvisionerFactoryTest {
    private val factory = ProvisionerFactory(emptyList(), emptyList())

    @Test
    fun `without credentials no hetzner provisioner is registered`() {
        factory.provisioner().use {
            it.registry.resourceProvisioners.none { p -> p is HetznerServerProvisioner } shouldBe true
        }
    }

    @Test
    fun `hetzner credentials register a provisioner for every hetzner resource`() {
        factory.provisioner(listOf(ProviderCredentials.HetznerCloud("token"))).use {
            val supported = it.registry.resourceProvisioners.map { p -> p.supportedResourceType }

            (HetznerServer::class in supported) shouldBe true
            (HetznerVolume::class in supported) shouldBe true
        }
    }

    @Test
    fun `all hetzner provisioners of one run share one api`() {
        factory.provisioner(listOf(ProviderCredentials.HetznerCloud("token"))).use {
            val apis =
                it.registry.resourceProvisioners
                    .filterIsInstance<de.solidblocks.provisioner.hetzner.cloud.BaseHetznerProvisioner>()
                    .map { p -> p.api }
                    .toSet()

            apis.size shouldBe 1
        }
    }

    @Test
    fun `close can be called and called again`() {
        val provisioner = factory.provisioner(listOf(ProviderCredentials.HetznerCloud("token")))
        provisioner.close()
        // ktor clients tolerate a second close; the drain path may close what a crash already did
        provisioner.close()
    }
}
