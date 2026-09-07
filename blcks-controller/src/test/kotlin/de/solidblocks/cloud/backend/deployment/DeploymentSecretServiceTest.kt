package de.solidblocks.cloud.backend.deployment

import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.ServiceEnvironmentId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.model.deployments.DeploymentSecretsRepository
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.cloud.model.serviceenvironments.ServiceEnvironmentsRepository
import de.solidblocks.cloud.model.services.ServicesRepository
import de.solidblocks.core.secret.SecretService
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired

/**
 * What a deployment carries beside its configuration version: the generation of each secret it
 * rolled out with.
 *
 * The type under test is `pages`, because it keeps two secrets of its own and needs no machine, so
 * a deployment of it can be created in a unit test. What is asserted is not about pages: it is that
 * a rotation leaves a deployment that was made before it reading what it was given.
 */
@BackendServiceTest
@DisableJobs
class DeploymentSecretServiceTest
    @Autowired
    constructor(
        private val deploymentService: DeploymentService,
        private val deploymentSecretService: DeploymentSecretService,
        private val secretService: SecretService,
        private val deploymentSecretsRepository: DeploymentSecretsRepository,
        private val servicesRepository: ServicesRepository,
        private val serviceEnvironmentsRepository: ServiceEnvironmentsRepository,
    ) {
        private data class Fixture(
            val service: ServiceId,
            val environment: EnvironmentId,
        )

        private fun fixture(modelTestbed: ModelTestbed): Fixture {
            val group = modelTestbed.resourceGroupFixture()
            val service =
                servicesRepository.create(
                    group.resourceGroup.id,
                    randomName("page"),
                    "pages",
                    adminPermissions(),
                    mapOf("image" to "nginx"),
                )
            return Fixture(service.id, group.environment.id)
        }

        private fun pair(fixture: Fixture): ServiceEnvironmentId =
            serviceEnvironmentsRepository
                .get(fixture.service, fixture.environment, adminPermissions())
                .shouldNotBeNull()
                .id

        @Test
        fun `a deployment pins the generation of every secret its type keeps`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed)

            val deployment = deploymentService.create(fixture.service, fixture.environment, null, adminPermissions())

            deploymentSecretService.generation(deployment.id, SecretType.PagesAccessKey) shouldBe 1
            deploymentSecretService.generation(deployment.id, SecretType.PagesSecretKey) shouldBe 1
        }

        /**
         * The point of the whole thing. Before pinning, a rotation reached every reader of the
         * running deployment at once - the probe logged in with a password the machine had never
         * been told, and reported the service unhealthy for holding the one it was given.
         */
        @Test
        fun `a rotation leaves the deployment made before it reading what it rolled out with`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed)
            val deployment = deploymentService.create(fixture.service, fixture.environment, null, adminPermissions())
            val rolledOut = deploymentSecretService.secret(deployment.id, SecretType.PagesAccessKey, pair(fixture)).shouldNotBeNull()

            secretService.rotate(SecretType.PagesAccessKey, pair(fixture), "the-rotated-key")

            deploymentSecretService.secret(deployment.id, SecretType.PagesAccessKey, pair(fixture)) shouldBe rolledOut
            secretService.get(SecretType.PagesAccessKey, pair(fixture)) shouldBe "the-rotated-key"
        }

        /** What rolls a rotated secret out: the next deployment pins the generation it finds. */
        @Test
        fun `a deployment made after a rotation pins the new generation`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed)
            val first = deploymentService.create(fixture.service, fixture.environment, null, adminPermissions())
            secretService.rotate(SecretType.PagesAccessKey, pair(fixture), "the-rotated-key")

            // a version of its own, because redeploying the running one is refused
            servicesRepository.update(fixture.service, mapOf("image" to "nginx:alpine"), adminPermissions())
            val second = deploymentService.create(fixture.service, fixture.environment, null, adminPermissions())

            deploymentSecretService.generation(second.id, SecretType.PagesAccessKey) shouldBe 2
            deploymentSecretService.secret(second.id, SecretType.PagesAccessKey, pair(fixture)) shouldBe "the-rotated-key"
            deploymentSecretService.secret(first.id, SecretType.PagesAccessKey, pair(fixture)) shouldNotBe "the-rotated-key"
        }

        /**
         * A deployment pins what its type declared when it was made, so a secret the type does not
         * declare has no pin - and the active generation is then the only answer there is.
         */
        @Test
        fun `a secret the deployment pinned nothing for reads the active generation`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed)
            val deployment = deploymentService.create(fixture.service, fixture.environment, null, adminPermissions())
            secretService.create(SecretType.ServicePostgresqlSuperuserPassword, pair(fixture), "not-a-pages-secret")

            deploymentSecretService.generation(deployment.id, SecretType.ServicePostgresqlSuperuserPassword).shouldBeNull()
            deploymentSecretService.secret(
                deployment.id,
                SecretType.ServicePostgresqlSuperuserPassword,
                pair(fixture),
            ) shouldBe "not-a-pages-secret"
        }

        /**
         * The other half of the rule above: a deployment that pinned a generation reads that
         * generation only. Answering the active one instead would give a probe, an export or a
         * linked service the value a rotation minted after this deployment rolled out - the secret
         * the running instance was never given, which is what the pin exists to prevent.
         */
        @Test
        fun `a pinned generation that resolves to nothing reads no secret`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed)
            val deployment = deploymentService.create(fixture.service, fixture.environment, null, adminPermissions())
            secretService.create(SecretType.ServicePostgresqlSuperuserPassword, pair(fixture), "the-active-value")

            // a generation this secret is not at, as a secret whose pinned generation is gone
            deploymentSecretsRepository.pin(
                deployment.id,
                mapOf(SecretType.ServicePostgresqlSuperuserPassword.secretName to 7),
            )

            deploymentSecretService.generation(deployment.id, SecretType.ServicePostgresqlSuperuserPassword) shouldBe 7
            deploymentSecretService
                .secret(deployment.id, SecretType.ServicePostgresqlSuperuserPassword, pair(fixture))
                .shouldBeNull()
            secretService.get(SecretType.ServicePostgresqlSuperuserPassword, pair(fixture)) shouldBe "the-active-value"
        }

        /** A resource of a deployment names the pinned generation, so an apply writes what it pinned. */
        @Test
        fun `the lookup a deployment hands the provisioner names its pinned generation`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed)
            val deployment = deploymentService.create(fixture.service, fixture.environment, null, adminPermissions())
            secretService.rotate(SecretType.PagesAccessKey, pair(fixture), "the-rotated-key")

            deploymentSecretService.lookup(deployment.id, SecretType.PagesAccessKey, pair(fixture)).generation shouldBe 1
        }
    }
