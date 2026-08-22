package de.solidblocks.cloud.backend.ansible

import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.base.entities.ProviderName
import de.solidblocks.base.entities.ProvisionerRunResourceId
import de.solidblocks.base.entities.ServerId
import de.solidblocks.base.entities.ServerName
import de.solidblocks.cloud.ansible.events.AnsibleEvent
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.backend.provider.ProviderService
import de.solidblocks.cloud.backend.server.ServerService
import de.solidblocks.cloud.backend.servertype.ServerTypeService
import de.solidblocks.cloud.controller.jobs.JobManager
import de.solidblocks.cloud.controller.testsupport.BackendServiceTestWithJobs
import de.solidblocks.cloud.model.ansible.AnsibleEventsRepository
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.servers.BaseServerEntity
import de.solidblocks.cloud.model.servertypes.DiskType
import de.solidblocks.provisioner.ansible.AnsibleRun
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.context.bean.override.mockito.MockitoBean
import java.util.UUID

@BackendServiceTestWithJobs
class AnsibleEventsServiceTest
    @Autowired
    constructor(
        private val ansibleEventsService: AnsibleEventsService,
        private val serverService: ServerService,
        private val serverTypeService: ServerTypeService,
        private val providerService: ProviderService,
        private val activityLogService: ActivityLogService,
        private val ansibleEventsRepository: AnsibleEventsRepository,
    ) {
        @MockitoBean
        val jobManager: JobManager = mock()

        private fun createServer(modelTestbed: ModelTestbed): BaseServerEntity {
            val fixture = modelTestbed.tenantFixture()
            providerService.getByName(ProviderName("libvirt"), adminPermissions())
                ?: providerService.create("libvirt", "libvirt", adminPermissions())
            serverTypeService.create("cx21", "libvirt", 2, 4096, 40, DiskType.SSD.literal, adminPermissions())
            return serverService
                .create(fixture.tenant.id, "web-1", "cx21", ResourcePermissions.tenantPermissions(fixture.tenant.name))
                .server
        }

        @Test
        fun `handle records a task start in the server's activity log`(modelTestbed: ModelTestbed) {
            val server = createServer(modelTestbed)

            ansibleEventsService.handle(server.id, server.name, AnsibleEvent.TaskStart("Install docker"), emptyMap(), "{}")

            activityLogService.logs(adminPermissions(), server.id).entries.map { it.line } shouldContain
                "ansible task 'Install docker' started"
        }

        @Test
        fun `handle does not log non-task events`(modelTestbed: ModelTestbed) {
            val server = createServer(modelTestbed)

            ansibleEventsService.handle(server.id, server.name, AnsibleEvent.Ok("10.0.0.5", "Install docker"), emptyMap(), "{}")

            activityLogService
                .logs(adminPermissions(), server.id)
                .entries
                .none { it.line.startsWith("ansible") } shouldBe true
        }

        @Test
        fun `handle records the raw event against the deployment and run its metadata names`(modelTestbed: ModelTestbed) {
            val server = createServer(modelTestbed)
            // unique per run: the testbed database outlives a single test run, so fixed ids
            // would pick up the rows an earlier run left behind
            val deployment = randomName("deploy")
            val meta =
                mapOf(
                    AnsibleRun.DEPLOYMENT_RESOURCE_ID to deployment,
                    AnsibleRun.PROVISIONER_RUN_RESOURCE_ID to "run-1",
                )

            ansibleEventsService.handle(
                server.id,
                server.name,
                AnsibleEvent.TaskStart("Install docker"),
                meta,
                """{"event":"task_start","task":"Install docker"}""",
            )

            val recorded = ansibleEventsRepository.list(DeploymentResourceId(deployment)).single()
            recorded.provisionerRunResourceId shouldBe ProvisionerRunResourceId("run-1")
            // kept as it arrived, not as the parser understood it
            recorded.event shouldContain "Install docker"
        }

        @Test
        fun `handle records every kind of event, not only the ones it logs`(modelTestbed: ModelTestbed) {
            val server = createServer(modelTestbed)
            val deployment = randomName("deploy")
            val meta =
                mapOf(
                    AnsibleRun.DEPLOYMENT_RESOURCE_ID to deployment,
                    AnsibleRun.PROVISIONER_RUN_RESOURCE_ID to "run-2",
                )

            ansibleEventsService.handle(server.id, server.name, AnsibleEvent.Ok("10.0.0.5", "Install docker"), meta, """{"event":"ok"}""")
            ansibleEventsService.handle(server.id, server.name, AnsibleEvent.PlayStart("all"), meta, """{"event":"play_start"}""")

            ansibleEventsRepository.list(DeploymentResourceId(deployment), ProvisionerRunResourceId("run-2")) shouldHaveSize 2
        }

        @Test
        fun `handle records nothing when the metadata names no deployment or run`(modelTestbed: ModelTestbed) {
            val server = createServer(modelTestbed)

            val deployment = randomName("deploy")

            // each on its own is not enough to file the event under
            ansibleEventsService.handle(
                server.id,
                server.name,
                AnsibleEvent.TaskStart("Install docker"),
                mapOf(AnsibleRun.DEPLOYMENT_RESOURCE_ID to deployment),
                "{}",
            )
            ansibleEventsService.handle(
                server.id,
                server.name,
                AnsibleEvent.TaskStart("Install docker"),
                mapOf(AnsibleRun.PROVISIONER_RUN_RESOURCE_ID to "run-3"),
                "{}",
            )

            ansibleEventsRepository.list(DeploymentResourceId(deployment)).shouldBeEmpty()
            // the task start is still logged; only the recording is skipped
            activityLogService.logs(adminPermissions(), server.id).entries.map { it.line } shouldContain
                "ansible task 'Install docker' started"
        }

        private fun statsEvent(
            failures: Int = 0,
            unreachable: Int = 0,
        ) =
            """{"meta": {}, "event": {"event": "stats", "hosts": {"10.0.0.5": {"ok": 3, "failures": $failures, "unreachable": $unreachable}}}}"""

        @Test
        fun `lastRunSuccessful is null when no run was ever recorded`() {
            ansibleEventsService.lastRunSuccessful(DeploymentResourceId(randomName("deploy"))).shouldBeNull()
        }

        @Test
        fun `lastRunSuccessful is true for a clean recap and false for failures or unreachable hosts`() {
            val clean = DeploymentResourceId(randomName("deploy"))
            ansibleEventsRepository.create(clean, ProvisionerRunResourceId("run-1"), statsEvent())
            ansibleEventsService.lastRunSuccessful(clean) shouldBe true

            val failed = DeploymentResourceId(randomName("deploy"))
            ansibleEventsRepository.create(failed, ProvisionerRunResourceId("run-1"), statsEvent(failures = 1))
            ansibleEventsService.lastRunSuccessful(failed) shouldBe false

            val unreachable = DeploymentResourceId(randomName("deploy"))
            ansibleEventsRepository.create(unreachable, ProvisionerRunResourceId("run-1"), statsEvent(unreachable = 1))
            ansibleEventsService.lastRunSuccessful(unreachable) shouldBe false
        }

        @Test
        fun `a run that died before its recap counts as failed`() {
            val deployment = DeploymentResourceId(randomName("deploy"))
            ansibleEventsRepository.create(
                deployment,
                ProvisionerRunResourceId("run-1"),
                """{"meta": {}, "event": {"event": "task_start", "task": "Install docker"}}""",
            )

            ansibleEventsService.lastRunSuccessful(deployment) shouldBe false
        }

        @Test
        fun `only the most recent run counts`() {
            val deployment = DeploymentResourceId(randomName("deploy"))
            // an old failure followed by a clean retry: the deployment is fine now
            ansibleEventsRepository.create(deployment, ProvisionerRunResourceId("run-1"), statsEvent(failures = 1))
            ansibleEventsRepository.create(deployment, ProvisionerRunResourceId("run-2"), statsEvent())

            ansibleEventsService.lastRunSuccessful(deployment) shouldBe true
        }

        @Test
        fun `one dirty recap fails a run with several plays`() {
            val deployment = DeploymentResourceId(randomName("deploy"))
            ansibleEventsRepository.create(deployment, ProvisionerRunResourceId("run-1"), statsEvent())
            ansibleEventsRepository.create(deployment, ProvisionerRunResourceId("run-1"), statsEvent(failures = 2))

            ansibleEventsService.lastRunSuccessful(deployment) shouldBe false
        }

        @Test
        fun `handle drops task events for unknown servers`() {
            ansibleEventsService.handle(
                ServerId(UUID.randomUUID()),
                ServerName("ghost"),
                AnsibleEvent.TaskStart("Install docker"),
                emptyMap(),
                "{}",
            )
        }
    }
