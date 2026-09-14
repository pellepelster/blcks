package de.solidblocks.cloud.backend.ansible

import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.base.entities.ProviderName
import de.solidblocks.base.entities.ProvisionerRunResourceId
import de.solidblocks.base.entities.ServerId
import de.solidblocks.base.entities.ServerName
import de.solidblocks.cloud.ansible.events.AnsibleEvent
import de.solidblocks.cloud.ansible.events.HostStats
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.backend.provider.ProviderService
import de.solidblocks.cloud.backend.server.ServerService
import de.solidblocks.cloud.backend.servertype.ServerTypeService
import de.solidblocks.cloud.controller.jobs.JobManager
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.model.ansible.AnsibleEventsRepository
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.servers.BaseServerEntity
import de.solidblocks.cloud.model.servers.EnvironmentServerEntity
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

@BackendServiceTest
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

        /**
         * A deployment and the machine it runs on: what a server may report events for. Every
         * fixture brings its own tenant, so two of them are two tenants.
         */
        private data class DeploymentFixture(
            val server: EnvironmentServerEntity,
            val deployment: DeploymentEntity,
        )

        private fun createDeployment(modelTestbed: ModelTestbed): DeploymentFixture {
            val fixture = modelTestbed.serviceFixture()
            val deployment =
                modelTestbed.deploymentsRepository.create(
                    fixture.service.id,
                    fixture.environment.id,
                    adminPermissions(),
                    version = 0,
                )

            return DeploymentFixture(fixture.server, deployment)
        }

        private fun createServer(modelTestbed: ModelTestbed): BaseServerEntity {
            val fixture = modelTestbed.tenantFixture()
            providerService.getByName(ProviderName("libvirt"), adminPermissions())
                ?: providerService.create("libvirt", "libvirt", adminPermissions())
            val serverType =
                serverTypeService.create("cx21", "libvirt", 2, 4096, 40, DiskType.SSD.literal, adminPermissions())
            return serverService
                .create(fixture.tenant.id, "web-1", serverType.id, ResourcePermissions.tenantPermissions(fixture.tenant.name))
                .server
        }

        @Test
        fun `handle keeps a task start out of the server's activity log`(modelTestbed: ModelTestbed) {
            val server = createServer(modelTestbed)

            ansibleEventsService.handle(server.id, server.name, AnsibleEvent.TaskStart("Install docker"), emptyMap(), "{}")

            // a run reports a line per task; the activity log records what someone did, not
            // the play-by-play of the machine being provisioned
            activityLogService
                .logs(adminPermissions(), server.id)
                .items
                .none { it.line.contains("ansible") } shouldBe true
        }

        @Test
        fun `handle does not log non-task events`(modelTestbed: ModelTestbed) {
            val server = createServer(modelTestbed)

            ansibleEventsService.handle(server.id, server.name, AnsibleEvent.Ok("10.0.0.5", "Install docker"), emptyMap(), "{}")

            activityLogService
                .logs(adminPermissions(), server.id)
                .items
                .none { it.line.startsWith("ansible") } shouldBe true
        }

        @Test
        fun `handle records the raw event against the deployment and run its metadata names`(modelTestbed: ModelTestbed) {
            val fixture = createDeployment(modelTestbed)
            val meta =
                mapOf(
                    AnsibleRun.DEPLOYMENT_RESOURCE_ID to fixture.deployment.resourceId.id,
                    AnsibleRun.PROVISIONER_RUN_RESOURCE_ID to "run-1",
                )

            ansibleEventsService.handle(
                fixture.server.id,
                fixture.server.name,
                AnsibleEvent.TaskStart("Install docker"),
                meta,
                """{"event":"task_start","task":"Install docker"}""",
            )

            val recorded = ansibleEventsRepository.list(fixture.deployment.resourceId).single()
            recorded.provisionerRunResourceId shouldBe ProvisionerRunResourceId("run-1")
            // kept as it arrived, not as the parser understood it
            recorded.event shouldContain "Install docker"
        }

        @Test
        fun `handle records every kind of event, not only the ones it logs`(modelTestbed: ModelTestbed) {
            val fixture = createDeployment(modelTestbed)
            val server = fixture.server
            val meta =
                mapOf(
                    AnsibleRun.DEPLOYMENT_RESOURCE_ID to fixture.deployment.resourceId.id,
                    AnsibleRun.PROVISIONER_RUN_RESOURCE_ID to "run-2",
                )

            ansibleEventsService.handle(server.id, server.name, AnsibleEvent.Ok("10.0.0.5", "Install docker"), meta, """{"event":"ok"}""")
            ansibleEventsService.handle(server.id, server.name, AnsibleEvent.PlayStart("all"), meta, """{"event":"play_start"}""")

            ansibleEventsRepository.list(fixture.deployment.resourceId, ProvisionerRunResourceId("run-2")) shouldHaveSize 2
        }

        @Test
        fun `handle records nothing when the metadata names no deployment or run`(modelTestbed: ModelTestbed) {
            // the deployment is the server's own, so the missing metadata is the only reason
            val fixture = createDeployment(modelTestbed)
            val server = fixture.server

            // each on its own is not enough to file the event under
            ansibleEventsService.handle(
                server.id,
                server.name,
                AnsibleEvent.TaskStart("Install docker"),
                mapOf(AnsibleRun.DEPLOYMENT_RESOURCE_ID to fixture.deployment.resourceId.id),
                "{}",
            )
            ansibleEventsService.handle(
                server.id,
                server.name,
                AnsibleEvent.TaskStart("Install docker"),
                mapOf(AnsibleRun.PROVISIONER_RUN_RESOURCE_ID to "run-3"),
                "{}",
            )

            ansibleEventsRepository.list(fixture.deployment.resourceId).shouldBeEmpty()
        }

        @Test
        fun `handle records nothing for a deployment that does not run on the reporting server`(modelTestbed: ModelTestbed) {
            // what one tenant's machine could otherwise write into another tenant's run history,
            // which is read back as the previous run when that deployment is planned next
            val fixture = createDeployment(modelTestbed)
            val other = createDeployment(modelTestbed)

            ansibleEventsService.handle(
                other.server.id,
                other.server.name,
                AnsibleEvent.Stats(mapOf("10.0.0.5" to HostStats(ok = 3))),
                mapOf(
                    AnsibleRun.DEPLOYMENT_RESOURCE_ID to fixture.deployment.resourceId.id,
                    AnsibleRun.PROVISIONER_RUN_RESOURCE_ID to "run-4",
                ),
                statsEvent(),
            )

            ansibleEventsRepository.list(fixture.deployment.resourceId).shouldBeEmpty()
            // and so the next run of that deployment is planned as if none ever ran
            ansibleEventsService.lastRunSuccessful(fixture.deployment.resourceId).shouldBeNull()
        }

        @Test
        fun `handle records nothing for a deployment that does not exist`(modelTestbed: ModelTestbed) {
            val fixture = createDeployment(modelTestbed)
            // unique per run: the testbed database outlives a single test run, so a fixed id
            // would pick up the rows an earlier run left behind
            val unknown = DeploymentResourceId(randomName("deploy"))

            ansibleEventsService.handle(
                fixture.server.id,
                fixture.server.name,
                AnsibleEvent.TaskStart("Install docker"),
                mapOf(
                    AnsibleRun.DEPLOYMENT_RESOURCE_ID to unknown.id,
                    AnsibleRun.PROVISIONER_RUN_RESOURCE_ID to "run-5",
                ),
                "{}",
            )

            ansibleEventsRepository.list(unknown).shouldBeEmpty()
        }

        @Test
        fun `handle records for a superseded deployment the server still runs`(modelTestbed: ModelTestbed) {
            // the last events of a run can arrive after a new deployment superseded it, and a
            // destroy job provisions the deployment it removes
            val fixture = createDeployment(modelTestbed)
            modelTestbed.deploymentsRepository.create(
                fixture.deployment.service.id,
                fixture.deployment.environment.id,
                adminPermissions(),
                version = 0,
            )

            ansibleEventsService.handle(
                fixture.server.id,
                fixture.server.name,
                AnsibleEvent.TaskStart("Install docker"),
                mapOf(
                    AnsibleRun.DEPLOYMENT_RESOURCE_ID to fixture.deployment.resourceId.id,
                    AnsibleRun.PROVISIONER_RUN_RESOURCE_ID to "run-6",
                ),
                "{}",
            )

            ansibleEventsRepository.list(fixture.deployment.resourceId) shouldHaveSize 1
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
