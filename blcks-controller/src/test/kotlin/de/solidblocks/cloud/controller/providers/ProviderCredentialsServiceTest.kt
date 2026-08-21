package de.solidblocks.cloud.controller.providers

import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.providers.hetzner.HetznerCloudProviderService
import de.solidblocks.cloud.controller.provisioner.ProviderCredentials
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired

@BackendServiceTest
@DisableJobs
class ProviderCredentialsServiceTest
    @Autowired
    constructor(
        private val providerCredentialsService: ProviderCredentialsService,
        private val hetznerCloudProviderService: HetznerCloudProviderService,
    ) {
        @Test
        fun `a serverless deployment needs no credentials`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val deployment =
                modelTestbed.deploymentsRepository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)

            providerCredentialsService.forDeployment(deployment).shouldBeEmpty()
        }

        @Test
        fun `a deployment on a libvirt server needs no credentials`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val deployment =
                modelTestbed.deploymentsRepository.create(
                    fixture.service.id,
                    fixture.environment.id,
                    adminPermissions(),
                    version = 0,
                    server = fixture.server.id,
                )

            providerCredentialsService.forDeployment(deployment).shouldBeEmpty()
        }

        @Test
        fun `a hetzner provider resolves to its stored api token`(modelTestbed: ModelTestbed) {
            val provider = hetznerCloudProviderService.create("hetzner-shared", "the-hcloud-token", adminPermissions())

            providerCredentialsService
                .forProvider(provider)
                .shouldBeInstanceOf<ProviderCredentials.HetznerCloud>()
                .apiToken shouldBe "the-hcloud-token"
        }

        @Test
        fun `a hetzner provider without a stored token fails loudly`(modelTestbed: ModelTestbed) {
            val provider = modelTestbed.providersRepository.create("hetzner-untokened", "hetzner-cloud", adminPermissions())

            shouldThrow<IllegalStateException> { providerCredentialsService.forProvider(provider) }
        }
    }
