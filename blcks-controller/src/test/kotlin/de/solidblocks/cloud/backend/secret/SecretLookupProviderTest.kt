package de.solidblocks.cloud.backend.secret

import de.solidblocks.cloud.api.TestLookupContext
import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.controller.testsupport.TEST_PROFILE
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.cloud.provisioner.ProvisionersRegistry
import de.solidblocks.core.lookup.SecretLookup
import de.solidblocks.core.lookup.SecretLookupProvider
import de.solidblocks.core.lookup.SecretRuntime
import de.solidblocks.core.secret.SecretService
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles

@ActiveProfiles(TEST_PROFILE)
@SpringBootTest(
    classes = [
        BackendServiceTestConfiguration::class,
    ],
    properties = [
        "solidblocks.secret-keys.1=insecure-default-secret-key",
    ],
)
@ExtendWith(ModelTestbedExtension::class)
class SecretLookupProviderTest
    @Autowired
    constructor(
        private val secretService: SecretService,
        private val secretLookupProvider: SecretLookupProvider,
        private val provisionersRegistry: ProvisionersRegistry,
    ) {
        @Test
        fun `lookup returns the decrypted secret`(modelTestbed: ModelTestbed) {
            val provider = modelTestbed.providerFixture().provider
            secretService.create(SecretType.SharedHetznerApiKey, provider.id, "the-api-key")

            val runtime =
                runBlocking {
                    secretLookupProvider.lookup(SecretLookup(SecretType.SharedHetznerApiKey, provider.id), TestLookupContext)
                }

            runtime.shouldNotBeNull()
            runtime.value shouldBe "the-api-key"
        }

        @Test
        fun `lookup returns null when the secret does not exist`(modelTestbed: ModelTestbed) {
            val provider = modelTestbed.providerFixture().provider

            runBlocking {
                secretLookupProvider.lookup(SecretLookup(SecretType.SharedHetznerApiKey, provider.id), TestLookupContext)
            }.shouldBeNull()
        }

        /**
         * What pinning is for: a resource of a deployment names the generation that deployment
         * rolled out with, so a rotation does not change the value it provisions with.
         */
        @Test
        fun `lookup of a pinned generation returns that generation, not the active one`(modelTestbed: ModelTestbed) {
            val serviceEnvironment = modelTestbed.serviceFixture().serviceEnvironment
            secretService.create(SecretType.PagesAccessKey, serviceEnvironment.id, "the-first-key")
            secretService.rotate(SecretType.PagesAccessKey, serviceEnvironment.id, "the-second-key")

            runBlocking {
                secretLookupProvider.lookup(
                    SecretLookup(SecretType.PagesAccessKey, serviceEnvironment.id, generation = 1),
                    TestLookupContext,
                )
            }.shouldNotBeNull().value shouldBe "the-first-key"

            runBlocking {
                secretLookupProvider.lookup(SecretLookup(SecretType.PagesAccessKey, serviceEnvironment.id), TestLookupContext)
            }.shouldNotBeNull().value shouldBe "the-second-key"
        }

        /**
         * Two generations have to be two resources: the name is the resource identity, so sharing
         * one would make a resource that depends on the new generation resolve to the applied one.
         */
        @Test
        fun `two generations of one secret are two lookups`(modelTestbed: ModelTestbed) {
            val serviceEnvironment = modelTestbed.serviceFixture().serviceEnvironment

            val first = SecretLookup(SecretType.PagesAccessKey, serviceEnvironment.id, generation = 1)
            val second = SecretLookup(SecretType.PagesAccessKey, serviceEnvironment.id, generation = 2)
            val active = SecretLookup(SecretType.PagesAccessKey, serviceEnvironment.id)

            (first.name == second.name) shouldBe false
            (first.name == active.name) shouldBe false
        }

        /** A pinned generation that is gone resolves to nothing, and never to the active one. */
        @Test
        fun `lookup of a generation that is gone returns null`(modelTestbed: ModelTestbed) {
            val provider = modelTestbed.providerFixture().provider
            secretService.create(SecretType.SharedHetznerApiKey, provider.id, "old-key")
            secretService.rotate(SecretType.SharedHetznerApiKey, provider.id, "new-key")

            runBlocking {
                secretLookupProvider.lookup(
                    SecretLookup(SecretType.SharedHetznerApiKey, provider.id, generation = 1),
                    TestLookupContext,
                )
            }.shouldBeNull()
        }

        @Test
        fun `runtime log text does not leak the secret value`() {
            SecretRuntime("s3cret").logText() shouldNotContain "s3cret"
        }

        @Test
        fun `registry resolves a secret lookup through the provider bean`(modelTestbed: ModelTestbed) {
            val provider = modelTestbed.providerFixture().provider
            secretService.create(SecretType.SharedHetznerApiKey, provider.id, "the-api-key")

            val runtime = provisionersRegistry.lookup(SecretLookup(SecretType.SharedHetznerApiKey, provider.id), TestLookupContext)

            runtime.shouldNotBeNull()
            runtime.value shouldBe "the-api-key"
        }
    }
