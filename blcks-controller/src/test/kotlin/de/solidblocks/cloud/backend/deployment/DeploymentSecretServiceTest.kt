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

        @Test
        fun `a rotation leaves the deployment made before it reading what it rolled out with`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed)
            val deployment = deploymentService.create(fixture.service, fixture.environment, null, adminPermissions())
            val rolledOut = deploymentSecretService.secret(deployment.id, SecretType.PagesAccessKey, pair(fixture)).shouldNotBeNull()

            secretService.rotate(SecretType.PagesAccessKey, pair(fixture), "the-rotated-key")

            deploymentSecretService.secret(deployment.id, SecretType.PagesAccessKey, pair(fixture)) shouldBe rolledOut
            secretService.get(SecretType.PagesAccessKey, pair(fixture)) shouldBe "the-rotated-key"
        }

        @Test
        fun `a deployment made after a rotation pins the new generation`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed)
            val first = deploymentService.create(fixture.service, fixture.environment, null, adminPermissions())
            secretService.rotate(SecretType.PagesAccessKey, pair(fixture), "the-rotated-key")

            servicesRepository.update(fixture.service, mapOf("image" to "nginx:alpine"), adminPermissions())
            val second = deploymentService.create(fixture.service, fixture.environment, null, adminPermissions())

            deploymentSecretService.generation(second.id, SecretType.PagesAccessKey) shouldBe 2
            deploymentSecretService.secret(second.id, SecretType.PagesAccessKey, pair(fixture)) shouldBe "the-rotated-key"
            deploymentSecretService.secret(first.id, SecretType.PagesAccessKey, pair(fixture)) shouldNotBe "the-rotated-key"
        }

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

        @Test
        fun `a pinned generation that resolves to nothing reads no secret`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed)
            val deployment = deploymentService.create(fixture.service, fixture.environment, null, adminPermissions())
            secretService.create(SecretType.ServicePostgresqlSuperuserPassword, pair(fixture), "the-active-value")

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

        @Test
        fun `the lookup a deployment hands the provisioner names its pinned generation`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed)
            val deployment = deploymentService.create(fixture.service, fixture.environment, null, adminPermissions())
            secretService.rotate(SecretType.PagesAccessKey, pair(fixture), "the-rotated-key")

            deploymentSecretService.lookup(deployment.id, SecretType.PagesAccessKey, pair(fixture)).generation shouldBe 1
        }
    }
