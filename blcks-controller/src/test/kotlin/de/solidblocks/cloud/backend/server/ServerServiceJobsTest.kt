package de.solidblocks.cloud.backend.server

import de.solidblocks.cloud.backend.Constants.jobGroupName
import de.solidblocks.cloud.backend.environment.EnvironmentMaintenanceWindowService
import de.solidblocks.cloud.backend.environment.model.MaintenanceRecurrence
import de.solidblocks.cloud.backend.environment.model.MaintenanceWindowRequest
import de.solidblocks.cloud.backend.server.maintenance.ServerMaintenanceResult
import de.solidblocks.cloud.backend.server.maintenance.ServerMaintenanceStateStore
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.controller.testsupport.hasJob
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.servers.EnvironmentServerEntity
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.quartz.JobKey
import org.quartz.Scheduler
import org.quartz.SimpleTrigger
import org.springframework.beans.factory.annotation.Autowired

/**
 * Which jobs a machine carries through its life: the diff and health check while it runs, the
 * destroy once its delete was asked for, and none at all once it is destroyed.
 */
@BackendServiceTest
// The scheduler stays stopped: this asserts what was scheduled, never what a run did.
@DisableJobs
class ServerServiceJobsTest
    @Autowired
    constructor(
        private val serverService: ServerService,
        private val scheduler: Scheduler,
        private val maintenanceStateStore: ServerMaintenanceStateStore,
        private val maintenanceWindowService: EnvironmentMaintenanceWindowService,
    ) {
        private fun server(modelTestbed: ModelTestbed): EnvironmentServerEntity = modelTestbed.serviceFixture().server

        @Test
        fun `createJobs gives a machine that runs its diff and health check jobs`(modelTestbed: ModelTestbed) {
            val server = server(modelTestbed)
            scheduler.clear()

            serverService.createJobs()

            scheduler.hasJob("ServerDiffJob", server) shouldBe true
            scheduler.hasJob("ServerHealthCheckJob", server) shouldBe true
            scheduler.hasJob("ServerMaintenanceCheckJob", server) shouldBe true
            scheduler.hasJob("ServerDestroyJob", server) shouldBe false
            // the environment of the fixture has no maintenance window
            scheduler.hasJob("ServerMaintenanceJob", server) shouldBe false
        }

        private val nightly = MaintenanceWindowRequest(MaintenanceRecurrence.daily, start = "02:00", end = "04:00")

        @Test
        fun `createJobs gives a machine the maintenance job when its environment has a window`(modelTestbed: ModelTestbed) {
            val server = server(modelTestbed)
            maintenanceWindowService.set(server.environment.id, nightly, adminPermissions()).shouldNotBeNull()
            scheduler.clear()

            serverService.createJobs()

            scheduler.hasJob("ServerMaintenanceJob", server) shouldBe true
        }

        /** The machines that exist when a window is set or removed follow it at once, not at the next start. */
        @Test
        fun `setting a window schedules the maintenance job and removing it deletes the job`(modelTestbed: ModelTestbed) {
            val server = server(modelTestbed)
            serverService.createJobs()
            scheduler.hasJob("ServerMaintenanceJob", server) shouldBe false

            maintenanceWindowService.set(server.environment.id, nightly, adminPermissions()).shouldNotBeNull()
            scheduler.hasJob("ServerMaintenanceJob", server) shouldBe true

            maintenanceWindowService.remove(server.environment.id, adminPermissions()) shouldBe true
            scheduler.hasJob("ServerMaintenanceJob", server) shouldBe false
            // the other jobs of the machine stay
            scheduler.hasJob("ServerDiffJob", server) shouldBe true
        }

        /** The state of the check is in memory only, so a start checks at once and then every 12 hours. */
        @Test
        fun `createJobs checks the machine for maintenance now and on the maintenance interval`(modelTestbed: ModelTestbed) {
            val server = server(modelTestbed)
            scheduler.clear()

            serverService.createJobs()

            val triggers = scheduler.getTriggersOfJob(JobKey.jobKey("ServerMaintenanceCheckJob", jobGroupName(server)))
            triggers.filterIsInstance<SimpleTrigger>().map { it.repeatInterval }.toSet() shouldBe
                setOf(43_200_000L, 0L)
        }

        @Test
        fun `startDestroy forgets the last maintenance check of the machine`(modelTestbed: ModelTestbed) {
            val server = server(modelTestbed)
            maintenanceStateStore.record(server.id, ServerMaintenanceResult.NotInstalled)

            serverService.requestDeletion(server.id, adminPermissions()).shouldNotBeNull()

            maintenanceStateStore.get(server.id).shouldBeNull()
            scheduler.hasJob("ServerMaintenanceCheckJob", server) shouldBe false
        }

        /** From the request on, the destroy is what reconciles the machine; nothing else may. */
        @Test
        fun `startDestroy hands the machine from its diff and health check jobs to the destroy job`(modelTestbed: ModelTestbed) {
            val server = server(modelTestbed)
            serverService.createJobs()
            scheduler.hasJob("ServerDiffJob", server) shouldBe true

            serverService.requestDeletion(server.id, adminPermissions()).shouldNotBeNull()

            scheduler.hasJob("ServerDiffJob", server) shouldBe false
            scheduler.hasJob("ServerHealthCheckJob", server) shouldBe false
            scheduler.hasJob("ServerDestroyJob", server) shouldBe true
        }

        /** The request survives a restart, so the destroy has to come back with it. */
        @Test
        fun `createJobs gives a machine being destroyed its destroy job back, not its diff`(modelTestbed: ModelTestbed) {
            val server = server(modelTestbed)
            serverService.requestDeletion(server.id, adminPermissions()).shouldNotBeNull()
            scheduler.clear()

            serverService.createJobs()

            scheduler.hasJob("ServerDestroyJob", server) shouldBe true
            scheduler.hasJob("ServerDiffJob", server) shouldBe false
        }

        /** A destroyed machine holds nothing, so a restart brings none of its jobs back. */
        @Test
        fun `createJobs skips a machine that is already destroyed`(modelTestbed: ModelTestbed) {
            val server = server(modelTestbed)
            serverService.requestDeletion(server.id, adminPermissions()).shouldNotBeNull()
            serverService.markDeleted(server, emptyList())
            scheduler.clear()

            serverService.createJobs()

            scheduler.hasJob("ServerDestroyJob", server) shouldBe false
            scheduler.hasJob("ServerDiffJob", server) shouldBe false
            scheduler.hasJob("ServerHealthCheckJob", server) shouldBe false
        }
    }
