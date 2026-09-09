package de.solidblocks.cloud.backend.deployment

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.entities.ResourceGroupId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.service.ServiceService
import de.solidblocks.cloud.controller.service.executableJarBytes
import de.solidblocks.cloud.controller.services.javaspring.JavaSpringService
import de.solidblocks.cloud.controller.services.javaspring.model.JavaSpringServiceConfig
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.controller.utils.ValidationErrorsException
import de.solidblocks.cloud.model.artifacts.ArtifactType
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.serviceenvironments.ServiceEnvironmentsRepository
import de.solidblocks.cloud.model.services.ServicesRepository
import de.solidblocks.core.artifact.ArtifactService
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.context.TestPropertySource

/**
 * A deployment brings the machine its service runs on, so it is what the server limit is felt
 * through. The limit itself is held in `ServerService.create` and covered by `ServerLimitTest`;
 * what this class asserts is that a deployment refused by it leaves nothing behind.
 *
 * One server per environment, so the second deployment into an environment is the refused one.
 */
@BackendServiceTest
@TestPropertySource(properties = ["solidblocks.limits.servers-per-environment=1"])
// The scheduler stays stopped: what a refused deployment left behind is the subject, never the
// effect of a job that ran against it.
@DisableJobs
class DeploymentServerLimitTest
    @Autowired
    constructor(
        private val deploymentService: DeploymentService,
        private val servicesRepository: ServicesRepository,
        private val serviceService: ServiceService,
        private val artifactService: ArtifactService,
        private val serviceEnvironmentsRepository: ServiceEnvironmentsRepository,
    ) {
        /**
         * A java-spring service with an application selected: the type runs on a server of its own,
         * so its first deployment names a server type and brings a machine.
         */
        private fun deployable(resourceGroup: ResourceGroupId): ServiceId {
            val service =
                servicesRepository.create(
                    resourceGroup,
                    randomName("service"),
                    JavaSpringService.TYPE,
                    adminPermissions(),
                )
            val artifact =
                artifactService.store(
                    ArtifactType.JavaSpringJar,
                    service.id,
                    filename = "app.jar",
                    contentType = "application/java-archive",
                    permissions = adminPermissions(),
                ) { executableJarBytes("first").inputStream() }
            serviceService.update(
                service.id,
                mapOf(JavaSpringServiceConfig.ARTIFACT to artifact.id.uuid.toString(), "foo" to "bar"),
                adminPermissions(),
            )
            return service.id
        }

        @Test
        fun `a deployment into a full environment is refused and leaves nothing behind`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.resourceGroupFixture()
            val serverType = modelTestbed.serverTypeFixture().serverType.id

            // takes the environment's one slot
            val first = deployable(fixture.resourceGroup.id)
            deploymentService.create(first, fixture.environment.id, null, adminPermissions(), serverType)

            val second = deployable(fixture.resourceGroup.id)
            val error =
                shouldThrow<ValidationErrorsException> {
                    deploymentService.create(second, fixture.environment.id, null, adminPermissions(), serverType)
                }

            error.errors.single().code shouldBe ErrorCodes.LIMIT_REACHED
            error.errors.single().field shouldBe ""
            error.errors.single().message shouldContain fixture.environment.name.name

            // the refusal rolls the whole deployment back: no second machine, no deployment row,
            // and no pair for the service that was turned away
            modelTestbed.environmentServersRepository
                .list(fixture.environment.id, adminPermissions())
                .filter { it.isActive } shouldHaveSize 1
            deploymentService.list(second, adminPermissions()).shouldHaveSize(0)
            serviceEnvironmentsRepository.get(second, fixture.environment.id, adminPermissions()).shouldBeNull()
        }
    }
