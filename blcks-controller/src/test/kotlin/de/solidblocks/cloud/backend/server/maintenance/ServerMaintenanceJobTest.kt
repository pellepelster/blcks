package de.solidblocks.cloud.backend.server.maintenance

import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.backend.environment.EnvironmentMaintenanceWindowService
import de.solidblocks.cloud.backend.environment.model.MaintenanceRecurrence
import de.solidblocks.cloud.backend.environment.model.MaintenanceWindowRequest
import de.solidblocks.cloud.backend.health.EntityHealthService
import de.solidblocks.cloud.backend.server.ServerHealthCheckJob
import de.solidblocks.cloud.backend.server.ServerService
import de.solidblocks.cloud.backend.status.EntityStatusService
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.controller.testsupport.anyArg
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.log.ActivityLogsRepository
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.cloud.model.servers.EnvironmentServerEntity
import de.solidblocks.cloud.model.servers.ServerStatus
import de.solidblocks.core.secret.SecretService
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.reset
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import org.quartz.JobDataMap
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.context.bean.override.mockito.MockitoBean
import java.time.Duration
import java.time.LocalTime
import java.time.ZoneOffset

@BackendServiceTest
// the test runs the job itself, and asserts what it did
@DisableJobs
class ServerMaintenanceJobTest
    @Autowired
    constructor(
        private val job: ServerMaintenanceJob,
        private val healthCheckJob: ServerHealthCheckJob,
        private val serverService: ServerService,
        private val secretService: SecretService,
        private val entityHealthService: EntityHealthService,
        private val entityStatusService: EntityStatusService,
        private val maintenanceWindowService: EnvironmentMaintenanceWindowService,
        private val activityLogsRepository: ActivityLogsRepository,
        private val store: ServerMaintenanceStateStore,
    ) {
        @MockitoBean
        val check: ServerMaintenanceCheck = mock()

        @MockitoBean
        val reboot: ServerReboot = mock()

        @BeforeEach
        fun resetMocks() = reset(check, reboot)

        private val needsReboot =
            ServerMaintenanceResult.Checked(
                NeedrestartParser.parse("NEEDRESTART-KCUR: 6.1.0-1\nNEEDRESTART-KEXP: 6.1.0-2\nNEEDRESTART-KSTA: 3\n"),
            )
        private val upToDate =
            ServerMaintenanceResult.Checked(
                NeedrestartParser.parse("NEEDRESTART-KCUR: 6.1.0-2\nNEEDRESTART-KEXP: 6.1.0-2\nNEEDRESTART-KSTA: 1\n"),
            )

        @Test
        fun `a server that needs it is restarted in its open window`(modelTestbed: ModelTestbed) {
            val server = eligibleServer(modelTestbed, windowOpen = true)
            val access = serverService.sshAccess(server)!!
            `when`(check.check(access)).thenReturn(needsReboot, upToDate)
            `when`(reboot.reboot(anyArg(), anyArg(), anyArg())).thenReturn(ServerRebootResult.Back)

            job.executeForEntity(server, JobDataMap()) shouldBe true

            verify(reboot).reboot(anyArg(), anyArg(), anyArg())
            store.lastReboot(server.id).shouldNotBeNull()
            // the check after the restart is what the tab shows
            store.get(server.id)!!.result shouldBe upToDate
            store.isRestarting(server.id) shouldBe false
            activity(server).map { it.second } shouldContainExactly
                listOf(
                    "server '${server.name.name}' is restarted in its maintenance window",
                    "server '${server.name.name}' is back after the restart",
                )
        }

        /** Kernel versions go to the log of the controller and the maintenance tab, not to the activity log. */
        @Test
        fun `the activity log names no kernel`(modelTestbed: ModelTestbed) {
            val server = eligibleServer(modelTestbed, windowOpen = true)
            `when`(check.check(serverService.sshAccess(server)!!)).thenReturn(needsReboot, needsReboot)
            `when`(reboot.reboot(anyArg(), anyArg(), anyArg())).thenReturn(ServerRebootResult.Back)

            job.executeForEntity(server, JobDataMap())

            val lines = activity(server).map { it.second }
            lines.last() shouldBe "server '${server.name.name}' still needs a restart after the restart"
            lines.forEach {
                it shouldNotContain "6.1.0"
                it shouldNotContain "kernel"
            }
        }

        @Test
        fun `a server is not restarted outside its window`(modelTestbed: ModelTestbed) {
            val server = eligibleServer(modelTestbed, windowOpen = false)

            job.executeForEntity(server, JobDataMap()) shouldBe true

            // the window rules come before the check, so the server is not even asked
            verifyNoInteractions(check, reboot)
            activity(server).shouldContainExactly(emptyList())
        }

        @Test
        fun `a server that no longer needs a restart is left alone`(modelTestbed: ModelTestbed) {
            val server = eligibleServer(modelTestbed, windowOpen = true)
            `when`(check.check(serverService.sshAccess(server)!!)).thenReturn(upToDate)

            job.executeForEntity(server, JobDataMap()) shouldBe true

            verify(reboot, never()).reboot(anyArg(), anyArg(), anyArg())
            store.get(server.id)!!.result shouldBe upToDate
        }

        @Test
        fun `a server that does not come back is an error`(modelTestbed: ModelTestbed) {
            val server = eligibleServer(modelTestbed, windowOpen = true)
            `when`(check.check(serverService.sshAccess(server)!!)).thenReturn(needsReboot)
            `when`(reboot.reboot(anyArg(), anyArg(), anyArg())).thenReturn(ServerRebootResult.Timeout)

            job.executeForEntity(server, JobDataMap()) shouldBe false

            activity(server).last() shouldBe
                (ActivityLogSeverity.error to "server '${server.name.name}' did not come back within 10 minutes after the restart")
            store.isRestarting(server.id) shouldBe false
        }

        @Test
        fun `a server is restarted once a window`(modelTestbed: ModelTestbed) {
            val server = eligibleServer(modelTestbed, windowOpen = true)
            `when`(check.check(serverService.sshAccess(server)!!)).thenReturn(needsReboot)
            `when`(reboot.reboot(anyArg(), anyArg(), anyArg())).thenReturn(ServerRebootResult.Back)

            job.executeForEntity(server, JobDataMap())
            job.executeForEntity(server, JobDataMap())

            verify(reboot).reboot(anyArg(), anyArg(), anyArg())
        }

        @Test
        fun `the health check skips a server that is being restarted`(modelTestbed: ModelTestbed) {
            val server = modelTestbed.serviceFixture().server
            healthCheckJob.skipReason(server).shouldBeNull()

            store.markRestarting(
                server.id,
                java.time.Instant
                    .now()
                    .plusSeconds(60),
            )
            healthCheckJob.skipReason(server).shouldNotBeNull()

            store.clearRestarting(server.id)
            healthCheckJob.skipReason(server).shouldBeNull()
        }

        /** The severity and line of each activity log entry of [server], oldest first. */
        private fun activity(server: EnvironmentServerEntity) =
            activityLogsRepository
                .list(adminPermissions(), server.id, 0, 100)
                .items
                .sortedBy { it.timestamp }
                .map { it.severity to it.line }

        /**
         * An idle, healthy server that can be reached over ssh, in an environment with a daily
         * window of four hours that either started an hour ago or starts in two hours.
         */
        private fun eligibleServer(
            modelTestbed: ModelTestbed,
            windowOpen: Boolean,
        ): EnvironmentServerEntity {
            val fixture = modelTestbed.serviceFixture()
            val server = fixture.server
            serverService.updateIpAddresses(server.id, "192.0.2.10", null, adminPermissions())
            secretService.create(SecretType.ServerSshPrivateKey, server.id, "private-key")
            secretService.create(SecretType.ServerSshHostPublicKey, server.id, "ssh-ed25519 AAAA")
            entityHealthService.updateStatus(server.id, HealthStatus.healthy)
            entityStatusService.updateStatus(server, ServerStatus.idle)

            val now = LocalTime.now(ZoneOffset.UTC)
            val quarter = now.withMinute(now.minute - now.minute % 15).withSecond(0).withNano(0)
            val start = if (windowOpen) quarter.minusHours(1) else quarter.plusHours(2)
            val end = start.plus(Duration.ofHours(4))
            maintenanceWindowService
                .set(
                    fixture.environment.id,
                    MaintenanceWindowRequest(MaintenanceRecurrence.daily, start = start.hhmm(), end = end.hhmm()),
                    adminPermissions(),
                ).shouldNotBeNull()

            return modelTestbed.environmentServersRepository.get(server.id, adminPermissions())!!
        }

        private fun LocalTime.hhmm() = "%02d:%02d".format(hour, minute)
    }
