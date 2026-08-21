package de.solidblocks.cloud.backend.deployment

import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.backend.Constants.jobGroupName
import de.solidblocks.cloud.backend.status.EntityStatusService
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.deployments.DeploymentStatus
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.quartz.JobKey
import org.quartz.Scheduler
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest

@SpringBootTest(
    classes = [
        BackendServiceTestConfiguration::class,
    ],
)
@DisableJobs
@ExtendWith(ModelTestbedExtension::class)
class DeploymentDiffJobTest
    @Autowired
    constructor(
        private val job: DeploymentDiffJob,
        private val entityStatusService: EntityStatusService,
        private val scheduler: Scheduler,
    ) {
        private fun deployment(modelTestbed: ModelTestbed): DeploymentEntity {
            val fixture = modelTestbed.serviceFixture()
            return modelTestbed.deploymentsRepository.create(
                fixture.service.id,
                fixture.environment.id,
                adminPermissions(),
                version = 0,
            )
        }

        private fun applyJob(deployment: DeploymentEntity) = JobKey.jobKey("DeploymentApplyJob", jobGroupName(deployment))

        @Test
        fun `onDiff applies a deployment that has no status yet`(modelTestbed: ModelTestbed) {
            val deployment = deployment(modelTestbed)

            job.onDiff(deployment, null)

            scheduler.checkExists(applyJob(deployment)) shouldBe true
        }

        @Test
        fun `onDiff applies a pending deployment`(modelTestbed: ModelTestbed) {
            val deployment = deployment(modelTestbed)
            entityStatusService.updateStatus(deployment, DeploymentStatus.pending)

            job.onDiff(deployment, DeploymentStatus.pending)

            scheduler.checkExists(applyJob(deployment)) shouldBe true
        }

        @Test
        fun `onDiff leaves a deployment that is past its first apply alone`(modelTestbed: ModelTestbed) {
            val deployment = deployment(modelTestbed)
            entityStatusService.updateStatus(deployment, DeploymentStatus.ok)

            job.onDiff(deployment, DeploymentStatus.ok)

            scheduler.checkExists(applyJob(deployment)) shouldBe false
        }
    }
