package de.solidblocks.cloud.backend.environment

import de.solidblocks.cloud.backend.status.EntityStatusService
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.controller.testsupport.hasJob
import de.solidblocks.cloud.model.environments.EnvironmentStatus
import de.solidblocks.cloud.model.extension.ModelTestbed
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.quartz.Scheduler
import org.springframework.beans.factory.annotation.Autowired

@BackendServiceTest
@DisableJobs
class EnvironmentDiffJobTest
    @Autowired
    constructor(
        private val job: EnvironmentDiffJob,
        private val entityStatusService: EntityStatusService,
        private val scheduler: Scheduler,
    ) {
        @Test
        fun `onDiff applies an environment that has no status yet`(modelTestbed: ModelTestbed) {
            val environment = modelTestbed.tenantFixture().environment

            job.onDiff(environment, null)

            scheduler.hasJob("EnvironmentApplyJob", environment) shouldBe true
        }

        @Test
        fun `onDiff applies an environment that is already idle`(modelTestbed: ModelTestbed) {
            val environment = modelTestbed.tenantFixture().environment
            entityStatusService.updateStatus(environment, EnvironmentStatus.idle)

            job.onDiff(environment, EnvironmentStatus.idle)

            scheduler.hasJob("EnvironmentApplyJob", environment) shouldBe true
        }
    }
