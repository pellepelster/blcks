package de.solidblocks.cloud.controller.service

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.cloud.backend.deployment.DeploymentSecretService
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.controller.testsupport.permissions
import de.solidblocks.cloud.controller.utils.ValidationErrorsException
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.created
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.cloud.model.services.ServicesRepository
import de.solidblocks.core.secret.SecretService
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired

/**
 * Rotating the secrets a service keeps in one environment.
 *
 * The type under test is `pages`, which keeps two secrets and needs no server, so a deployment of
 * it can be made here. What is asserted holds for any type with secrets: the pair gets new
 * generations, the service gets a version carrying them, and the running deployment stays.
 */
@BackendServiceTest
@DisableJobs
class ServiceSecretRotationTest
    @Autowired
    constructor(
        private val serviceService: ServiceService,
        private val deploymentService: DeploymentService,
        private val deploymentSecretService: DeploymentSecretService,
        private val secretService: SecretService,
        private val servicesRepository: ServicesRepository,
    ) {
        private data class Fixture(
            val service: ServiceId,
            val environment: EnvironmentId,
        )

        private fun fixture(
            modelTestbed: ModelTestbed,
            type: String = "pages",
        ): Fixture {
            val group = modelTestbed.resourceGroupFixture()
            val service =
                servicesRepository.create(
                    group.resourceGroup.id,
                    randomName("service"),
                    type,
                    adminPermissions(),
                    mapOf("image" to "nginx"),
                )
            return Fixture(service.id, group.environment.id)
        }

        private fun pair(fixture: Fixture) =
            deploymentService.serviceEnvironment(fixture.service, fixture.environment, adminPermissions()).shouldNotBeNull()

        @Test
        fun `rotate mints a new generation of every secret the type keeps`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed)
            deploymentService.create(fixture.service, fixture.environment, null, adminPermissions())
            val before = secretService.get(SecretType.PagesAccessKey, pair(fixture).id).shouldNotBeNull()

            val rotation =
                serviceService.rotateSecrets(fixture.service, fixture.environment, adminPermissions()).shouldNotBeNull()

            rotation.secrets shouldBe 2
            secretService.activeGeneration(SecretType.PagesAccessKey, pair(fixture).id) shouldBe 2
            secretService.activeGeneration(SecretType.PagesSecretKey, pair(fixture).id) shouldBe 2
            secretService.get(SecretType.PagesAccessKey, pair(fixture).id) shouldNotBe before
        }

        /**
         * The version is what makes the rotation reachable: a redeploy of the version already
         * running is refused, so without one of its own the new secrets could never be rolled out.
         */
        @Test
        fun `rotate writes a configuration version that carries the new secrets`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed)
            deploymentService.create(fixture.service, fixture.environment, null, adminPermissions())
            val configuration = serviceService.getConfiguration(fixture.service, adminPermissions())

            val rotation =
                serviceService.rotateSecrets(fixture.service, fixture.environment, adminPermissions()).shouldNotBeNull()

            rotation.version shouldBe 1
            servicesRepository.get(fixture.service, adminPermissions()).shouldNotBeNull().version shouldBe 1
            // the same document, at a version of its own - a rotation configures nothing
            serviceService.getConfiguration(fixture.service, adminPermissions()) shouldBe configuration
        }

        /**
         * What the rotation leaves alone. The deployment pins the generation it was made with, so
         * it keeps provisioning and probing with the secret its server was given until the version
         * the rotation wrote is deployed.
         */
        @Test
        fun `rotate leaves the running deployment on the generation it rolled out with`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed)
            val deployment = deploymentService.create(fixture.service, fixture.environment, null, adminPermissions())
            val rolledOut = deploymentSecretService.secret(deployment.id, SecretType.PagesAccessKey, pair(fixture).id)

            serviceService.rotateSecrets(fixture.service, fixture.environment, adminPermissions())

            deploymentSecretService.generation(deployment.id, SecretType.PagesAccessKey) shouldBe 1
            deploymentSecretService.secret(deployment.id, SecretType.PagesAccessKey, pair(fixture).id) shouldBe rolledOut
        }

        /** And what makes it effective: the deployment of the version the rotation wrote. */
        @Test
        fun `deploying the version the rotation wrote rolls the new secrets out`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed)
            deploymentService.create(fixture.service, fixture.environment, null, adminPermissions())
            val rotation =
                serviceService.rotateSecrets(fixture.service, fixture.environment, adminPermissions()).shouldNotBeNull()

            val next = deploymentService.create(fixture.service, fixture.environment, rotation.version, adminPermissions())

            next.version shouldBe rotation.version
            deploymentSecretService.generation(next.id, SecretType.PagesAccessKey) shouldBe 2
            deploymentSecretService.secret(next.id, SecretType.PagesAccessKey, pair(fixture).id) shouldBe
                secretService.get(SecretType.PagesAccessKey, pair(fixture).id)
        }

        /**
         * Two environments of a service hold two sets of secrets, so rotating one must not touch
         * the other - the whole reason the action asks which environment it is about.
         */
        @Test
        fun `rotate leaves the other environments of the service alone`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed)
            val other =
                modelTestbed.environmentsRepository
                    .create(
                        tenant =
                            servicesRepository
                                .get(fixture.service, adminPermissions())!!
                                .resourceGroup.tenant.id,
                        name = randomName("staging"),
                        publicDefault = false,
                        permissions = adminPermissions(),
                    ).created()
            deploymentService.create(fixture.service, fixture.environment, null, adminPermissions())
            deploymentService.create(fixture.service, other.id, null, adminPermissions())
            val otherPair = deploymentService.serviceEnvironment(fixture.service, other.id, adminPermissions()).shouldNotBeNull()
            val untouched = secretService.get(SecretType.PagesAccessKey, otherPair.id)

            serviceService.rotateSecrets(fixture.service, fixture.environment, adminPermissions())

            secretService.activeGeneration(SecretType.PagesAccessKey, otherPair.id) shouldBe 1
            secretService.get(SecretType.PagesAccessKey, otherPair.id) shouldBe untouched
        }

        @Test
        fun `rotate refuses a type that keeps no secrets of its own`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed, type = "java-spring")

            shouldThrow<ValidationErrorsException> {
                serviceService.rotateSecrets(fixture.service, fixture.environment, adminPermissions())
            }.errors.single().code shouldBe ErrorCodes.SECRET_ROTATION_NOT_SUPPORTED
        }

        /**
         * No pair means no secrets: minting a set for an environment the service never ran in would
         * leave credentials lying around for a cluster that does not exist.
         */
        @Test
        fun `rotate refuses an environment the service has never run in`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed)

            shouldThrow<ValidationErrorsException> {
                serviceService.rotateSecrets(fixture.service, fixture.environment, adminPermissions())
            }.errors.single().code shouldBe ErrorCodes.SERVICE_NOT_IN_ENVIRONMENT
        }

        @Test
        fun `rotate answers nothing for a service the permissions cannot see`(modelTestbed: ModelTestbed) {
            val fixture = fixture(modelTestbed)
            val stranger = modelTestbed.tenantFixture()

            serviceService.rotateSecrets(fixture.service, fixture.environment, stranger.tenant.permissions) shouldBe null
        }
    }
