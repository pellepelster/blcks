package de.solidblocks.cloud.backend.server

import de.solidblocks.cloud.backend.status.EntityStatusService
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.controller.testsupport.hasJob
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.servers.EnvironmentServerEntity
import de.solidblocks.cloud.model.servers.ServerStatus
import io.kotest.matchers.shouldBe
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
