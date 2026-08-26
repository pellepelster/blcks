package de.solidblocks.cloud.controller.providers.aws

import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.core.secret.SecretService
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired

@BackendServiceTest
@DisableJobs
class AwsProviderServiceTest
    @Autowired
    constructor(
        private val awsProviderService: AwsProviderService,
        private val secretService: SecretService,
    ) {
        @Test
        fun `create stores the account credentials as secrets of the provider`(modelTestbed: ModelTestbed) {
            val provider = awsProviderService.create("aws-account", "the-access-key-id", "the-secret-access-key", adminPermissions())

            provider.type shouldBe AwsProviderService.PROVIDER_TYPE
            secretService.get(SecretType.SharedAwsAccessKeyId, provider.id) shouldBe "the-access-key-id"
            secretService.get(SecretType.SharedAwsSecretAccessKey, provider.id) shouldBe "the-secret-access-key"
        }

        @Test
        fun `the access key sink stores the key on the environment`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()

            awsProviderService
                .accessKeySink(fixture.environment.id)
                .store("tenant1-default", "AKIAEXAMPLE", "the-secret-access-key")

            secretService.get(SecretType.EnvironmentAwsAccessKeyId, fixture.environment.id) shouldBe "AKIAEXAMPLE"
            secretService.get(SecretType.EnvironmentAwsSecretAccessKey, fixture.environment.id) shouldBe "the-secret-access-key"
        }

        @Test
        fun `a re-created user replaces the key of the run before it`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.tenantFixture()
            val sink = awsProviderService.accessKeySink(fixture.environment.id)

            sink.store("tenant1-default", "AKIAFIRST", "first-secret")
            sink.store("tenant1-default", "AKIASECOND", "second-secret")

            secretService.get(SecretType.EnvironmentAwsAccessKeyId, fixture.environment.id) shouldBe "AKIASECOND"
            secretService.get(SecretType.EnvironmentAwsSecretAccessKey, fixture.environment.id) shouldBe "second-secret"
        }

        @Test
        fun `no registered account is no account rather than an error`() {
            awsProviderService.provider().shouldBeNull()
        }

        @Test
        fun `two registered accounts are refused`(modelTestbed: ModelTestbed) {
            awsProviderService.create("aws-a", "id-a", "secret-a", adminPermissions())
            awsProviderService.create("aws-b", "id-b", "secret-b", adminPermissions())

            shouldThrow<IllegalStateException> { awsProviderService.provider() }
        }
    }
