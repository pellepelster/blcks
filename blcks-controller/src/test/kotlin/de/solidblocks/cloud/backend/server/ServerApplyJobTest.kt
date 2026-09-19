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

/**
 * The apply is a one-shot the diff schedules, so it is built here the way the job factory builds
 * it rather than taken from the context.
 */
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

        /**
         * The apply takes the machine's lock, the one the destroy of a deployment on this server
         * takes. An apply queued before the delete was asked for would otherwise provision the
         * machine a destroy is emptying, and hold the lock the destroy waits for.
         */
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

        /**
         * The machine joins the environment's subnet by a lookup, and that subnet appears in the
         * environment's group only once the environment has a server. So the first apply of the
         * first server would create the machine and then fail the lookup; the gate makes it wait
         * for the environment instead.
         */
        @Test
        fun `waits for the environment that holds the subnet`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()

            val parent = job.parentEntity(fixture.server).shouldNotBeNull()
            parent.reference.id shouldBe fixture.environment.id
            // the gate reads the raw status timeline, so the binding to the parent's vocabulary matters
            parent.statusOf("working") shouldBe EnvironmentStatus.working
            parent.statusOf("idle") shouldBe EnvironmentStatus.idle

            EnvironmentStatus.working.isReady shouldBe false
            EnvironmentStatus.pending.isReady shouldBe false
            EnvironmentStatus.idle.isReady shouldBe true
        }

        /**
         * The apply provisions into the environment, thus it waits for the environment to answer -
         * the gate every job that changes its entity has (see `BaseEntityJob.parentHealthAllowsRun`).
         * An environment with no reading yet is not healthy either: the first apply of the first
         * server waits for the first check rather than running against an environment nobody asked.
         */
        @Test
        fun `waits for the environment to be healthy`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val parent = job.parentEntity(fixture.server).shouldNotBeNull().reference

            // no health result at all, the state of a freshly created environment
            job.parentHealthAllowsRun(fixture.server, parent) shouldBe false

            entityHealthService.updateStatus(fixture.environment.id, HealthStatus.unhealthy)
            job.parentHealthAllowsRun(fixture.server, parent) shouldBe false

            entityHealthService.updateStatus(fixture.environment.id, HealthStatus.healthy)
            job.parentHealthAllowsRun(fixture.server, parent) shouldBe true
        }
    }
