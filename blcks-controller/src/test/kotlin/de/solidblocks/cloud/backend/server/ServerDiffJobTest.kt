package de.solidblocks.cloud.backend.server

import de.solidblocks.cloud.backend.status.EntityStatusService
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.jobs.JobTurn
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.controller.testsupport.hasJob
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.servers.EnvironmentServerEntity
import de.solidblocks.cloud.model.servers.ServerStatus
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test
import org.quartz.Scheduler
import org.springframework.beans.factory.annotation.Autowired

@BackendServiceTest
@DisableJobs
class ServerDiffJobTest
    @Autowired
    constructor(
        private val job: ServerDiffJob,
        private val entityStatusService: EntityStatusService,
        private val scheduler: Scheduler,
    ) {
        private fun server(modelTestbed: ModelTestbed): EnvironmentServerEntity = modelTestbed.serviceFixture().server

        /**
         * The starvation this gate exists for: [de.solidblocks.cloud.backend.deployment.DeploymentDestroyJob]
         * locks on the machine and repeats on the diff interval, and so does this job, so a diff
         * that keeps taking the lock leaves the destroy nothing to win.
         */
        @Test
        fun `stands aside while a deployment is being taken off the machine`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val deployment =
                modelTestbed.deploymentsRepository.create(
                    fixture.service.id,
                    fixture.environment.id,
                    adminPermissions(),
                    version = 0,
                )

            // nothing is going, so the diff runs
            job.turn(fixture.server) shouldBe JobTurn.Run

            modelTestbed.deploymentsRepository.requestDeletion(deployment.id, adminPermissions())
            job.turn(fixture.server).shouldBeInstanceOf<JobTurn.StandAside>()

            // and it picks up again on the tick after the destroy finished
            modelTestbed.deploymentsRepository.markDeleted(deployment.id).marked shouldBe true
            job.turn(fixture.server) shouldBe JobTurn.Run
        }

        @Test
        fun `onDiff applies a server that has no status yet`(modelTestbed: ModelTestbed) {
            val server = server(modelTestbed)

            job.onDiff(server, null)

            scheduler.hasJob("ServerApplyJob", server) shouldBe true
        }

        @Test
        fun `onDiff applies a pending server`(modelTestbed: ModelTestbed) {
            val server = server(modelTestbed)
            entityStatusService.updateStatus(server, ServerStatus.pending)

            job.onDiff(server, ServerStatus.pending)

            scheduler.hasJob("ServerApplyJob", server) shouldBe true
        }

        @Test
        fun `onDiff leaves a server that is past its first apply alone`(modelTestbed: ModelTestbed) {
            val server = server(modelTestbed)
            entityStatusService.updateStatus(server, ServerStatus.idle)

            job.onDiff(server, ServerStatus.idle)

            scheduler.hasJob("ServerApplyJob", server) shouldBe false
        }
    }
