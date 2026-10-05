package de.solidblocks.cloud.backend.server

import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.backend.health.EntityHealthService
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.model.environments.EnvironmentStatus
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.servers.EnvironmentServersRepository
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.ApplicationContext

@BackendServiceTest
@DisableJobs
class ServerApplyJobTest
    @Autowired
    constructor(
        private val applicationContext: ApplicationContext,
        private val repository: EnvironmentServersRepository,
        private val service: ServerService,
        private val entityHealthService: EntityHealthService,
    ) {
        private val job get() = ServerApplyJob(applicationContext, repository, service)

        @Test
        fun `skips its fire while a deployment is being taken off the machine`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val deployment =
                modelTestbed.deploymentsRepository.create(
                    fixture.service.id,
                    fixture.environment.id,
                    adminPermissions(),
                    version = 0,
                )

            job.skipReason(fixture.server).shouldBeNull()

            modelTestbed.deploymentsRepository.requestDeletion(deployment.id, adminPermissions())
            job.skipReason(fixture.server).shouldNotBeNull()

            modelTestbed.deploymentsRepository.markDeleted(deployment.id).marked shouldBe true
            job.skipReason(fixture.server).shouldBeNull()
        }

        @Test
        fun `waits for the environment that holds the subnet`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()

            val parent = job.parentEntity(fixture.server).shouldNotBeNull()
            parent.reference.id shouldBe fixture.environment.id
            parent.statusOf("working") shouldBe EnvironmentStatus.working
            parent.statusOf("idle") shouldBe EnvironmentStatus.idle

            EnvironmentStatus.working.isReady shouldBe false
            EnvironmentStatus.pending.isReady shouldBe false
            EnvironmentStatus.idle.isReady shouldBe true
        }

        @Test
        fun `waits for the environment to be healthy`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val parent = job.parentEntity(fixture.server).shouldNotBeNull().reference

            job.parentHealthAllowsRun(fixture.server, parent) shouldBe false

            entityHealthService.updateStatus(fixture.environment.id, HealthStatus.unhealthy)
            job.parentHealthAllowsRun(fixture.server, parent) shouldBe false

            entityHealthService.updateStatus(fixture.environment.id, HealthStatus.healthy)
            job.parentHealthAllowsRun(fixture.server, parent) shouldBe true
        }
    }
