package de.solidblocks.cloud.backend.environment

import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.provisioner.hetzner.cloud.network.HetznerNetwork
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired

/**
 * The network an environment provisions as its own resource group. It comes from the providers of
 * the environment's servers, so it is only there once a server sits on a provider that has
 * networks. The resources are only built here, never applied.
 */
@BackendServiceTest
@DisableJobs
class EnvironmentServiceResourceGroupTest
    @Autowired
    constructor(
        private val environmentService: EnvironmentService,
    ) {
        @Test
        fun `an environment without servers provisions nothing`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()

            val group = environmentService.createResourceGroup(fixture.environment)

            group.name shouldBe "environment-${fixture.environment.resourceId}"
            group.resources.shouldBeEmpty()
        }

        @Test
        fun `an environment with libvirt servers only provisions nothing`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()

            environmentService.createResourceGroup(fixture.environment).resources.shouldBeEmpty()
        }

        @Test
        fun `an environment with a hetzner server provisions its network under the tenant and environment name`(
            modelTestbed: ModelTestbed,
        ) {
            val fixture = modelTestbed.tenantFixture()
            val hetzner = modelTestbed.providersRepository.create("hetzner", "hetzner-cloud", adminPermissions())
            val serverType = modelTestbed.serverTypeFixture(hetzner).serverType
            modelTestbed.environmentServersRepository.create(serverType.id, "server-1", fixture.environment.id, adminPermissions())
            modelTestbed.environmentServersRepository.create(serverType.id, "server-2", fixture.environment.id, adminPermissions())

            val group = environmentService.createResourceGroup(fixture.environment)

            group.name shouldBe "environment-${fixture.environment.resourceId}"
            // one network for the provider, however many servers sit on it
            val network = group.resources.filterIsInstance<HetznerNetwork>().single()
            network.name shouldBe ModelConstants.networkName(fixture.environment)
            network.name shouldBe "${fixture.tenant.name.name}-${fixture.environment.name.name}"
            network.ipRange shouldBe "10.0.0.0/16"
        }

        @Test
        fun `servers on two providers of the same type are refused rather than provisioned`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()
            listOf("hetzner-a", "hetzner-b").forEach { name ->
                val provider = modelTestbed.providersRepository.create(name, "hetzner-cloud", adminPermissions())
                val serverType = modelTestbed.serverTypeFixture(provider).serverType
                modelTestbed.environmentServersRepository.create(serverType.id, "server-$name", fixture.environment.id, adminPermissions())
            }

            shouldThrow<IllegalStateException> { environmentService.createResourceGroup(fixture.environment) }
        }
    }
