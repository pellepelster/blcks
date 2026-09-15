package de.solidblocks.cloud.backend.deployment

import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.backend.status.EntityStatusService
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.controller.testsupport.hasJob
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.deployments.DeploymentStatus
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.servers.ServerStatus
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.quartz.Scheduler
import org.springframework.beans.factory.annotation.Autowired

@BackendServiceTest
@DisableJobs
class DeploymentDiffJobTest
    @Autowired
    constructor(
        private val job: DeploymentDiffJob,
        private val entityStatusService: EntityStatusService,
        private val activityLogService: ActivityLogService,
        private val scheduler: Scheduler,
    ) {
        /** [pinServer] false leaves the pair unpinned, so the deployment runs on no machine. */
        private fun deployment(
            modelTestbed: ModelTestbed,
            pinServer: Boolean = true,
        ): DeploymentEntity {
            val fixture = modelTestbed.serviceFixture(pinServer = pinServer)
            return modelTestbed.deploymentsRepository.create(
                fixture.service.id,
                fixture.environment.id,
                adminPermissions(),
                version = 0,
            )
        }

        @Test
        fun `onDiff applies a deployment that has no status yet`(modelTestbed: ModelTestbed) {
            val deployment = deployment(modelTestbed)

            job.onDiff(deployment, null)

            scheduler.hasJob("DeploymentApplyJob", deployment) shouldBe true
        }

        @Test
        fun `onDiff applies a pending deployment`(modelTestbed: ModelTestbed) {
            val deployment = deployment(modelTestbed)
            entityStatusService.updateStatus(deployment, DeploymentStatus.pending)

            job.onDiff(deployment, DeploymentStatus.pending)

            scheduler.hasJob("DeploymentApplyJob", deployment) shouldBe true
        }

        /**
         * A deployment taken out of the wait has not been applied yet, so its first apply must not
         * cost another diff interval.
         */
        @Test
        fun `onDiff applies a deployment that was waiting for its server`(modelTestbed: ModelTestbed) {
            val deployment = deployment(modelTestbed)
            entityStatusService.updateStatus(deployment, DeploymentStatus.waiting)

            job.onDiff(deployment, DeploymentStatus.waiting)

            scheduler.hasJob("DeploymentApplyJob", deployment) shouldBe true
        }

        @Test
        fun `onDiff leaves a deployment that is past its first apply alone`(modelTestbed: ModelTestbed) {
            val deployment = deployment(modelTestbed)
            entityStatusService.updateStatus(deployment, DeploymentStatus.idle)

            job.onDiff(deployment, DeploymentStatus.idle)

            scheduler.hasJob("DeploymentApplyJob", deployment) shouldBe false
        }

        /** A diff of a deployment being deleted would schedule the apply that puts everything back. */
        @Test
        fun `the diff is done with a deployment whose delete was asked for`(modelTestbed: ModelTestbed) {
            val deployment = deployment(modelTestbed)
            job.isDone(deployment) shouldBe false

            modelTestbed.deploymentsRepository.requestDeletion(deployment.id, adminPermissions())

            job.isDone(modelTestbed.deploymentsRepository.get(deployment.id, adminPermissions())!!) shouldBe true
        }

        @Test
        fun `a serverless deployment waits for no parent`(modelTestbed: ModelTestbed) {
            job.parentEntity(deployment(modelTestbed, pinServer = false)).shouldBeNull()
        }

        /** What the parent gate of the base job records, so the console says why nothing happens. */
        @Test
        fun `a deployment whose server is not ready reads as waiting`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val deployment =
                modelTestbed.deploymentsRepository.create(
                    fixture.service.id,
                    fixture.environment.id,
                    adminPermissions(),
                    version = 0,
                )

            job.onParentNotReady(deployment, "waits for ${fixture.server.logText()}, whose provisioner status is 'pending'")

            entityStatusService.latest(deployment).shouldNotBeNull().status shouldBe DeploymentStatus.waiting
            // the status alone does not say what is waited for, so the activity log names the machine
            activityLogService
                .logs(adminPermissions(), deployment.id)
                .items
                .map { it.line }
                .filter { it.contains("waits for") } shouldHaveSize 1
        }

        /** The gate is read before the lock is taken, so a fire can land inside a running apply. */
        @Test
        fun `a deployment being applied keeps its status`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val deployment =
                modelTestbed.deploymentsRepository.create(
                    fixture.service.id,
                    fixture.environment.id,
                    adminPermissions(),
                    version = 0,
                )
            entityStatusService.updateStatus(deployment, DeploymentStatus.working)

            job.onParentNotReady(deployment, "waits for ${fixture.server.logText()} to become healthy")

            entityStatusService.latest(deployment).shouldNotBeNull().status shouldBe DeploymentStatus.working
        }

        /** A wait that goes on says so once; the gate fires every few seconds. */
        @Test
        fun `a deployment that already waits is not recorded again`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val deployment =
                modelTestbed.deploymentsRepository.create(
                    fixture.service.id,
                    fixture.environment.id,
                    adminPermissions(),
                    version = 0,
                )

            job.onParentNotReady(deployment, "waits for ${fixture.server.logText()}, which has no provisioner status yet")
            val first = entityStatusService.latest(deployment).shouldNotBeNull()

            job.onParentNotReady(deployment, "waits for ${fixture.server.logText()} to become healthy")

            entityStatusService.latest(deployment).shouldNotBeNull().id shouldBe first.id
            activityLogService
                .logs(adminPermissions(), deployment.id)
                .items
                .map { it.line }
                .filter { it.contains("waits for") } shouldHaveSize 1
        }

        @Test
        fun `a deployment on a server waits for that server`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val deployment =
                modelTestbed.deploymentsRepository.create(
                    fixture.service.id,
                    fixture.environment.id,
                    adminPermissions(),
                    version = 0,
                )

            val parent = job.parentEntity(deployment).shouldNotBeNull()
            parent.reference.id shouldBe fixture.server.id
            // the gate reads the raw status timeline, so the binding to the server's vocabulary matters
            parent.statusOf("idle") shouldBe ServerStatus.idle
        }
    }
