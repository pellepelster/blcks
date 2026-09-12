package de.solidblocks.cloud.backend.deployment

import de.solidblocks.base.entities.ServiceId
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.backend.Constants.jobName
import de.solidblocks.cloud.backend.status.EntityStatusService
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.jobs.JobTurn
import de.solidblocks.cloud.controller.service.ServiceManager
import de.solidblocks.cloud.controller.service.model.ConfigurationOptionContainer
import de.solidblocks.cloud.controller.service.model.ConfigurationOptionContainerType
import de.solidblocks.cloud.controller.service.model.DeploymentHealthContext
import de.solidblocks.cloud.controller.service.model.ServiceFrontendConfiguration
import de.solidblocks.cloud.controller.service.model.ServiceFrontendConfigurationCreateWizard
import de.solidblocks.cloud.controller.service.model.ServiceFrontendConfigurationEditor
import de.solidblocks.cloud.controller.service.model.TextConfigurationOption
import de.solidblocks.cloud.controller.services.pages.PagesService
import de.solidblocks.cloud.controller.testsupport.TEST_PROFILE
import de.solidblocks.cloud.controller.testsupport.hasJob
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.deployments.DeploymentStatus
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.services.ServicesRepository
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.quartz.JobDataMap
import org.quartz.Scheduler
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles

/**
 * A service type whose health check the test drives. It reports what [result] says, and records
 * what the job handed it.
 */
class HealthTestServiceManager : ServiceManager {
    override val type = TYPE

    override val frontendConfiguration =
        ServiceFrontendConfiguration(
            type,
            ServiceFrontendConfigurationCreateWizard("Health test", emptyList()),
            ServiceFrontendConfigurationEditor(
                "Health test",
                listOf(
                    ConfigurationOptionContainer(
                        id = "general",
                        type = ConfigurationOptionContainerType.vertical,
                        options = listOf(TextConfigurationOption("name")),
                    ),
                ),
            ),
        )

    /** No machine: the tests deploy it without one, and its health check reaches nothing. */
    override val requiresServer = false

    override val supportsHealthCheck = true

    /** What the health check does; the bean is shared, so every test sets what it needs. */
    var result: (DeploymentHealthContext) -> HealthStatus = { HealthStatus.healthy }

    val seenConfigurations = mutableListOf<Map<String, Any>>()

    override fun healthCheck(context: DeploymentHealthContext): HealthStatus {
        seenConfigurations.add(context.configuration)
        return result(context)
    }

    fun reset() {
        result = { HealthStatus.healthy }
        seenConfigurations.clear()
    }

    companion object {
        const val TYPE = "health-test"
    }
}

@ActiveProfiles(TEST_PROFILE)
@SpringBootTest(
    classes = [
        BackendServiceTestConfiguration::class,
        HealthTestServiceManager::class,
    ],
)
@ExtendWith(ModelTestbedExtension::class)
@DisableJobs
class DeploymentHealthCheckJobTest
    @Autowired
    constructor(
        private val job: DeploymentHealthCheckJob,
        private val deploymentService: DeploymentService,
        private val servicesRepository: ServicesRepository,
        private val manager: HealthTestServiceManager,
        private val scheduler: Scheduler,
        private val entityStatusService: EntityStatusService,
    ) {
        @BeforeEach
        fun resetManager() = manager.reset()

        private fun deploy(
            modelTestbed: ModelTestbed,
            type: String = HealthTestServiceManager.TYPE,
            configuration: Map<String, Any> = emptyMap(),
        ): DeploymentEntityFixture {
            val fixture = modelTestbed.resourceGroupFixture()
            val service =
                servicesRepository.create(
                    fixture.resourceGroup.id,
                    randomName("service"),
                    type,
                    adminPermissions(),
                    configuration,
                )
            return DeploymentEntityFixture(
                service.id,
                deploymentService.create(service.id, fixture.environment.id, null, adminPermissions()),
            )
        }

        data class DeploymentEntityFixture(
            val service: ServiceId,
            val deployment: DeploymentEntity,
        )

        @Test
        fun `the health check of the service type is what the job records`(modelTestbed: ModelTestbed) {
            val fixture = deploy(modelTestbed)
            manager.result = { HealthStatus.healthy }

            job.healthCheck(fixture.deployment, JobDataMap()) shouldBe HealthStatus.healthy
        }

        @Test
        fun `a health check that fails is unhealthy, not an error of the job`(modelTestbed: ModelTestbed) {
            val fixture = deploy(modelTestbed)
            manager.result = { throw IllegalStateException("the instance refused the connection") }

            job.healthCheck(fixture.deployment, JobDataMap()) shouldBe HealthStatus.unhealthy
        }

        /**
         * The machine is the server's own business, and `ServerHealthCheckJob` reports it. A
         * deployment that cannot be reached says nothing about the service.
         */
        @Test
        fun `a deployment whose machine cannot be reached reports no health`(modelTestbed: ModelTestbed) {
            val fixture = deploy(modelTestbed)
            // the deployment has no server, so the first use of the context cannot open a session
            manager.result = { context -> context.forwardPort(5432) { HealthStatus.healthy } }

            job.healthCheck(fixture.deployment, JobDataMap()) shouldBe HealthStatus.unknown
        }

        @Test
        fun `a type without a health check reports no health`(modelTestbed: ModelTestbed) {
            val fixture = deploy(modelTestbed, type = PagesService.TYPE)

            job.healthCheck(fixture.deployment, JobDataMap()) shouldBe HealthStatus.unknown
        }

        /** What is deployed is probed, not what somebody configured after the rollout. */
        @Test
        fun `the manager is handed the configuration of the version the deployment rolled out`(modelTestbed: ModelTestbed) {
            val fixture = deploy(modelTestbed, configuration = mapOf("probe" to "deployed"))
            servicesRepository.update(fixture.service, mapOf("probe" to "configured since"), adminPermissions())

            job.healthCheck(fixture.deployment, JobDataMap())

            manager.seenConfigurations.last()["probe"] shouldBe "deployed"
        }

        @Test
        fun `a deployment that was never rolled out is not probed`(modelTestbed: ModelTestbed) {
            val fixture = deploy(modelTestbed)

            // The machine answers long before the rollout onto it is complete, thus a reading taken
            // now tells nothing about the service.
            job.turn(fixture.deployment).shouldBeInstanceOf<JobTurn.StandAside>()
        }

        @Test
        fun `a deployment is probed once its first rollout is complete`(modelTestbed: ModelTestbed) {
            val fixture = deploy(modelTestbed)
            entityStatusService.updateStatus(fixture.deployment, DeploymentStatus.idle)

            job.turn(fixture.deployment) shouldBe JobTurn.Run
        }

        @Test
        fun `a deployment that rolled out once stays probed whatever its status does after`(modelTestbed: ModelTestbed) {
            val fixture = deploy(modelTestbed)
            entityStatusService.updateStatus(fixture.deployment, DeploymentStatus.idle)

            // A subsequent rollout, and a diff that fails, must not take the health of a service
            // that runs away.
            entityStatusService.updateStatus(fixture.deployment, DeploymentStatus.working)
            job.turn(fixture.deployment) shouldBe JobTurn.Run

            entityStatusService.updateStatus(fixture.deployment, DeploymentStatus.error)
            job.turn(fixture.deployment) shouldBe JobTurn.Run
        }

        @Test
        fun `a status short of a complete rollout does not open the gate`(modelTestbed: ModelTestbed) {
            val fixture = deploy(modelTestbed)

            entityStatusService.updateStatus(fixture.deployment, DeploymentStatus.pending)
            job.turn(fixture.deployment).shouldBeInstanceOf<JobTurn.StandAside>()

            entityStatusService.updateStatus(fixture.deployment, DeploymentStatus.working)
            job.turn(fixture.deployment).shouldBeInstanceOf<JobTurn.StandAside>()

            entityStatusService.updateStatus(fixture.deployment, DeploymentStatus.error)
            job.turn(fixture.deployment).shouldBeInstanceOf<JobTurn.StandAside>()
        }

        @Test
        fun `a redeploy waits for a rollout of its own`(modelTestbed: ModelTestbed) {
            val fixture = deploy(modelTestbed)
            entityStatusService.updateStatus(fixture.deployment, DeploymentStatus.idle)

            // a redeploy rolls out a version the environment does not run yet
            servicesRepository.update(fixture.service, mapOf("probe" to "next"), adminPermissions())
            val redeployed = deploymentService.create(fixture.service, fixture.deployment.environment.id, null, adminPermissions())

            // A redeploy is a new deployment with a timeline of its own, and it gets a new machine.
            redeployed.id shouldNotBe fixture.deployment.id
            job.turn(redeployed).shouldBeInstanceOf<JobTurn.StandAside>()
        }

        @Test
        fun `a deployment of a type with a health check is given the job`(modelTestbed: ModelTestbed) {
            val fixture = deploy(modelTestbed)

            scheduler.hasJob(jobName(DeploymentHealthCheckJob::class.java), fixture.deployment) shouldBe true
        }

        @Test
        fun `a deployment of a type without a health check is not`(modelTestbed: ModelTestbed) {
            val fixture = deploy(modelTestbed, type = PagesService.TYPE)

            scheduler.hasJob(jobName(DeploymentHealthCheckJob::class.java), fixture.deployment) shouldBe false
            // the diff job is scheduled for every deployment, whatever its type
            scheduler.hasJob(jobName(DeploymentDiffJob::class.java), fixture.deployment) shouldBe true
        }

        @Test
        fun `the health check announces its steps so a stopped run can abandon them`(modelTestbed: ModelTestbed) {
            val fixture = deploy(modelTestbed)
            val steps = mutableListOf<String>()
            manager.result = { context ->
                context.checkInterrupted("probe")
                steps.add("probe")
                HealthStatus.healthy
            }

            job.healthCheck(fixture.deployment, JobDataMap()) shouldBe HealthStatus.healthy

            steps shouldContain "probe"
        }
    }
