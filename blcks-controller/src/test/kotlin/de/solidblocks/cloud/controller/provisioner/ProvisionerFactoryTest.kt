package de.solidblocks.cloud.controller.provisioner

import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.cloud.ansible.Ansible
import de.solidblocks.provisioner.ansible.AnsibleRolesProvisioner
import de.solidblocks.provisioner.ansible.AnsibleRun
import de.solidblocks.provisioner.hetzner.cloud.server.HetznerServer
import de.solidblocks.provisioner.hetzner.cloud.server.HetznerServerProvisioner
import de.solidblocks.provisioner.hetzner.cloud.volume.HetznerVolume
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class ProvisionerFactoryTest {
    private val factory = ProvisionerFactory(emptyList(), emptyList(), Ansible(), "http://localhost:8080/api/v1/ansible/events")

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
    fun `an ansible provisioner is registered whether or not there is a target`() {
        factory.provisioner().use {
            it.registry.resourceProvisioners.count { p -> p is AnsibleRolesProvisioner } shouldBe 1
        }
        factory.provisioner(ansibleTarget = AnsibleTarget(DeploymentResourceId("deploy-1"), "notify-token")).use {
            it.registry.resourceProvisioners.count { p -> p is AnsibleRolesProvisioner } shouldBe 1
        }
    }

    @Test
    fun `every run gets its own run id, under the deployment it was given`() {
        val runs =
            (1..3).map {
                factory.provisioner(ansibleTarget = AnsibleTarget(DeploymentResourceId("deploy-1"), "notify-token")).use { provisioner ->
                    provisioner.registry.resourceProvisioners
                        .filterIsInstance<AnsibleRolesProvisioner>()
                        .single()
                        .run
                        .shouldNotBeNull()
                }
            }

        runs.map { it.deploymentResourceId.id }.toSet() shouldBe setOf("deploy-1")
        runs.map { it.notifyToken }.toSet() shouldBe setOf("notify-token")
        // what makes it a run id: a second run of the same deployment is a different one
        runs.map { it.runResourceId.id }.toSet() shouldHaveSize 3

        runs.first().eventMetadata() shouldBe
            mapOf(
                AnsibleRun.DEPLOYMENT_RESOURCE_ID to "deploy-1",
                AnsibleRun.PROVISIONER_RUN_RESOURCE_ID to runs.first().runResourceId.id,
            )
    }

    @Test
    fun `close can be called and called again`() {
        val provisioner = factory.provisioner(listOf(ProviderCredentials.HetznerCloud("token")))
        provisioner.close()
        // ktor clients tolerate a second close; the drain path may close what a crash already did
        provisioner.close()
    }
}
