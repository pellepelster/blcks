package de.solidblocks.cloud.controller.providers

import de.solidblocks.base.entities.ServerId
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.providers.aws.AwsProviderService
import de.solidblocks.cloud.controller.providers.aws.SolidblocksAwsConfiguration
import de.solidblocks.cloud.controller.providers.hetzner.HetznerCloudProviderService
import de.solidblocks.cloud.controller.provisioner.ProviderCredentials
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import io.kotest.assertions.assertSoftly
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
        private val awsProviderService: AwsProviderService,
        private val awsConfiguration: SolidblocksAwsConfiguration,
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
        fun `a libvirt server needs no credentials`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()

            providerCredentialsService.forServer(fixture.server.id).shouldBeEmpty()
        }

        @Test
        fun `an environment without servers needs no credentials`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()

            providerCredentialsService.forEnvironment(fixture.environment.id).shouldBeEmpty()
        }

        @Test
        fun `an environment with libvirt servers needs no credentials`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()

            providerCredentialsService.forEnvironment(fixture.environment.id).shouldBeEmpty()
        }

        @Test
        fun `an environment with hetzner servers resolves the provider's token once`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()
            val provider = hetznerCloudProviderService.create("hetzner-env", "the-hcloud-token", adminPermissions())
            val serverType = modelTestbed.serverTypeFixture(provider).serverType
            modelTestbed.environmentServersRepository.create(serverType.id, "server-1", fixture.environment.id, adminPermissions())
            modelTestbed.environmentServersRepository.create(serverType.id, "server-2", fixture.environment.id, adminPermissions())

            providerCredentialsService
                .forEnvironment(fixture.environment.id)
                .single()
                .shouldBeInstanceOf<ProviderCredentials.HetznerCloud>()
                .apiToken shouldBe "the-hcloud-token"
        }

        @Test
        fun `an unknown server fails loudly`() {
            shouldThrow<IllegalStateException> { providerCredentialsService.forServer(ServerId(newId())) }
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

        @Test
        fun `an aws provider resolves to its stored credentials and the configured region`(modelTestbed: ModelTestbed) {
            val provider = awsProviderService.create("aws-shared", "the-access-key-id", "the-secret-access-key", adminPermissions())

            assertSoftly(providerCredentialsService.forProvider(provider).shouldBeInstanceOf<ProviderCredentials.Aws>()) {
                it.accessKeyId shouldBe "the-access-key-id"
                it.secretAccessKey shouldBe "the-secret-access-key"
                it.region shouldBe awsConfiguration.region
            }
        }

        @Test
        fun `an aws provider without stored credentials fails loudly`(modelTestbed: ModelTestbed) {
            val provider = modelTestbed.providersRepository.create("aws-uncredentialed", "aws", adminPermissions())

            shouldThrow<IllegalStateException> { providerCredentialsService.forProvider(provider) }
        }

        @Test
        fun `an environment without servers still needs the aws credentials its bucket is created with`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()
            awsProviderService.create("aws-env", "the-access-key-id", "the-secret-access-key", adminPermissions())

            providerCredentialsService
                .forEnvironment(fixture.environment.id)
                .single()
                .shouldBeInstanceOf<ProviderCredentials.Aws>()
                .accessKeyId shouldBe "the-access-key-id"
        }
    }
