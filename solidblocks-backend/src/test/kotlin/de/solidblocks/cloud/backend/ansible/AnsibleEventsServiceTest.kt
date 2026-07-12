package de.solidblocks.cloud.backend.ansible

import de.solidblocks.cloud.ansible.events.AnsibleEvent
import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.backend.jobs.JobCleanupExtension
import de.solidblocks.cloud.backend.jobs.JobManager
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.backend.provider.ProviderService
import de.solidblocks.cloud.backend.server.ServersService
import de.solidblocks.cloud.backend.servertype.ServerTypeService
import de.solidblocks.cloud.model.entities.ProviderName
import de.solidblocks.cloud.model.entities.ServerId
import de.solidblocks.cloud.model.entities.ServerName
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.servers.BaseServerEntity
import de.solidblocks.cloud.model.servertypes.DiskType
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mockito.mock
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.bean.override.mockito.MockitoBean
import java.util.UUID

@SpringBootTest(
    classes = [
        BackendServiceTestConfiguration::class,
    ],
)
@ExtendWith(JobCleanupExtension::class, ModelTestbedExtension::class)
class AnsibleEventsServiceTest
    @Autowired
    constructor(
        private val ansibleEventsService: AnsibleEventsService,
        private val serversService: ServersService,
        private val serverTypeService: ServerTypeService,
        private val providerService: ProviderService,
        private val activityLogService: ActivityLogService,
    ) {
        @MockitoBean
        val jobManager: JobManager = mock()

        private fun createServer(modelTestbed: ModelTestbed): BaseServerEntity {
            val fixture = modelTestbed.tenantFixture()
            providerService.getByName(ProviderName("libvirt"), adminPermissions())
                ?: providerService.create("libvirt", "libvirt", adminPermissions())
            serverTypeService.create("cx21", "libvirt", 2, 4096, 40, DiskType.SSD.literal, adminPermissions())
            return serversService
                .create(fixture.tenant.id, "web-1", "cx21", ResourcePermissions.tenantPermissions(fixture.tenant.name))
                .server
        }

        @Test
        fun `handle records a task start in the server's activity log`(modelTestbed: ModelTestbed) {
            val server = createServer(modelTestbed)

            ansibleEventsService.handle(server.id, server.name, AnsibleEvent.TaskStart("Install docker"), emptyMap())

            activityLogService.logs(adminPermissions(), server.id).entries.map { it.line } shouldContain
                "ansible task 'Install docker' started"
        }

        @Test
        fun `handle does not log non-task events`(modelTestbed: ModelTestbed) {
            val server = createServer(modelTestbed)

            ansibleEventsService.handle(server.id, server.name, AnsibleEvent.Ok("10.0.0.5", "Install docker"), emptyMap())

            activityLogService
                .logs(adminPermissions(), server.id)
                .entries
                .none { it.line.startsWith("ansible") } shouldBe true
        }

        @Test
        fun `handle drops task events for unknown servers`() {
            ansibleEventsService.handle(
                ServerId(UUID.randomUUID()),
                ServerName("ghost"),
                AnsibleEvent.TaskStart("Install docker"),
                emptyMap(),
            )
        }
    }
