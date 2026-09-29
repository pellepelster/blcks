package de.solidblocks.cloud.backend.server

import de.solidblocks.base.ErrorCodes
import de.solidblocks.cloud.backend.environment.EnvironmentMaintenanceWindowService
import de.solidblocks.cloud.backend.environment.model.MaintenanceRecurrence
import de.solidblocks.cloud.backend.environment.model.MaintenanceWindowRequest
import de.solidblocks.cloud.backend.server.maintenance.NeedrestartParser
import de.solidblocks.cloud.backend.server.maintenance.ServerMaintenanceResult
import de.solidblocks.cloud.backend.server.maintenance.ServerMaintenanceStateStore
import de.solidblocks.cloud.backend.server.model.ServerMaintenanceResponse
import de.solidblocks.cloud.backend.server.model.ServerMaintenanceStatus
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.controller.testsupport.hasJob
import de.solidblocks.cloud.controller.utils.ValidationErrorsException
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import org.quartz.Scheduler
import org.springframework.beans.factory.annotation.Autowired
import java.time.Instant

/** What the maintenance tab of a server shows, and when a restart can be asked for by hand. */
@BackendServiceTest
// the scheduler stays stopped: this asserts what was scheduled, never what a run did
@DisableJobs
class ServerMaintenanceServiceTest
    @Autowired
    constructor(
        private val serverService: ServerService,
        private val store: ServerMaintenanceStateStore,
        private val maintenanceWindowService: EnvironmentMaintenanceWindowService,
        private val scheduler: Scheduler,
    ) {
        private val needsReboot = ServerMaintenanceResult.Checked(NeedrestartParser.parse("NEEDRESTART-KSTA: 3\n"))
        private val upToDate = ServerMaintenanceResult.Checked(NeedrestartParser.parse("NEEDRESTART-KSTA: 1\n"))

        private val nightly = MaintenanceWindowRequest(MaintenanceRecurrence.daily, start = "02:00", end = "04:00")

        @Test
        fun `a server that was not checked since the start answers checked false`(modelTestbed: ModelTestbed) {
            val server = modelTestbed.serviceFixture().server

            serverService.maintenance(server.id, adminPermissions()) shouldBe ServerMaintenanceResponse.NOT_CHECKED
        }

        @Test
        fun `the maintenance of a server is its last check`(modelTestbed: ModelTestbed) {
            val server = modelTestbed.serviceFixture().server
            store.record(server.id, ServerMaintenanceResult.NotInstalled)

            serverService.maintenance(server.id, adminPermissions())!!.status shouldBe ServerMaintenanceStatus.NOT_INSTALLED
        }

        /** Without a window nothing restarts the server on its own, so the reader can ask for it. */
        @Test
        fun `a server that needs a restart and has no window can be restarted by hand`(modelTestbed: ModelTestbed) {
            val server = modelTestbed.serviceFixture().server
            store.record(server.id, needsReboot)

            val maintenance = serverService.maintenance(server.id, adminPermissions())!!
            maintenance.canTrigger shouldBe true
            maintenance.nextWindow.shouldBeNull()

            serverService.triggerMaintenance(server.id, adminPermissions()).shouldNotBeNull()
            scheduler.hasJob("ServerMaintenanceJob", server) shouldBe true
        }

        /** With a window the server is restarted in it, on its own; the tab says when. */
        @Test
        fun `a server whose environment has a window shows the next window and cannot be restarted by hand`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            store.record(fixture.server.id, needsReboot)
            maintenanceWindowService.set(fixture.environment.id, nightly, adminPermissions()).shouldNotBeNull()

            val maintenance =
                serverService.maintenance(fixture.server.id, adminPermissions(), Instant.parse("2026-10-03T12:00:00Z"))!!
            maintenance.canTrigger shouldBe false
            maintenance.nextWindow!!.start shouldBe Instant.parse("2026-10-04T02:00:00Z")
            maintenance.nextWindow.end shouldBe Instant.parse("2026-10-04T04:00:00Z")

            shouldThrow<ValidationErrorsException> {
                serverService.triggerMaintenance(fixture.server.id, adminPermissions())
            }.errors.single().message shouldContain "maintenance window"
        }

        @Test
        fun `a server that needs no restart cannot be restarted by hand`(modelTestbed: ModelTestbed) {
            val server = modelTestbed.serviceFixture().server

            // not checked yet
            serverService.maintenance(server.id, adminPermissions())!!.canTrigger shouldBe false

            store.record(server.id, upToDate)
            serverService.maintenance(server.id, adminPermissions())!!.canTrigger shouldBe false
            shouldThrow<ValidationErrorsException> {
                serverService.triggerMaintenance(server.id, adminPermissions())
            }.errors.single().code shouldBe ErrorCodes.REJECTED
        }

        @Test
        fun `a server that is being restarted cannot be restarted again`(modelTestbed: ModelTestbed) {
            val server = modelTestbed.serviceFixture().server
            store.record(server.id, needsReboot)
            store.markRestarting(server.id, Instant.now().plusSeconds(60))

            val maintenance = serverService.maintenance(server.id, adminPermissions())!!
            maintenance.restarting shouldBe true
            maintenance.canTrigger shouldBe false
        }
    }
