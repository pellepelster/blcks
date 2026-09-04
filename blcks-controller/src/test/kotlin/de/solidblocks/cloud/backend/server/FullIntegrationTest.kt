package de.solidblocks.cloud.backend.server

import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.backend.health.EntityHealthService
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.backend.provider.ProviderService
import de.solidblocks.cloud.backend.servertype.ServerTypeService
import de.solidblocks.cloud.backend.status.EntityStatusService
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.testsupport.permissions
import de.solidblocks.cloud.controller.testsupport.seedServerType
import de.solidblocks.cloud.model.environments.EnvironmentStatus
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.servers.ServerStatus
import de.solidblocks.cloud.model.tenants.TenantStatus
import de.solidblocks.provisioner.libvirt.LibvirtCleanupExtension
import io.kotest.matchers.shouldBe
import org.awaitility.kotlin.atMost
import org.awaitility.kotlin.await
import org.awaitility.kotlin.until
import org.awaitility.kotlin.withPollInterval
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import java.net.ServerSocket
import java.time.Duration.ofMinutes
import java.time.Duration.ofSeconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration

@SpringBootTest(
    classes = [
        BackendServiceTestConfiguration::class,
    ],
    webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT,
)
@Import(AnsibleEventsHttpTestConfiguration::class)
@ActiveProfiles("test")
@Tag("integration")
@ExtendWith(ModelTestbedExtension::class, LibvirtCleanupExtension::class)
class FullIntegrationTest
    @Autowired
    constructor(
        private val serverService: ServerService,
        private val serverTypeService: ServerTypeService,
        private val providerService: ProviderService,
        private val healthService: EntityHealthService,
        private val statusService: EntityStatusService,
        @Autowired private val tenantService: TenantService,
        private val activityLogService: ActivityLogService,
    ) {
        companion object {
            // free ephemeral port so the embedded server never collides with a locally
            // running backend on the default 8080
            private val port = ServerSocket(0).use { it.localPort }

            @JvmStatic
            @DynamicPropertySource
            fun ansibleEventsProperties(registry: DynamicPropertyRegistry) {
                registry.add("server.port") { port }
                registry.add("solidblocks.addresses.ansible-events-url") { "http://localhost:$port/api/v1/ansible/events" }
            }
        }

        @Test
        fun `a created tenant, its environment and a server in it all reach ok`(modelTestbed: ModelTestbed) {
            val tenant = tenantService.create(randomName("tenant"), adminPermissions())

            await withPollInterval (ofSeconds(1)) atMost (20.seconds.toJavaDuration()) until {
                val status = statusService.latest(tenant)?.status
                println("${tenant.logText()}: $status")
                status == TenantStatus.ok
            }
            await withPollInterval (ofSeconds(1)) atMost (20.seconds.toJavaDuration()) until
                {
                    val status = statusService.latest(tenant.environments.single().id, EnvironmentStatus::class)?.status
                    println("${tenant.environments.single().logText()}: $status")
                    status == EnvironmentStatus.ok
                }

            val serverType = seedServerType(providerService, serverTypeService, "cx21")

            val server = serverService.create(tenant.id, "web-1", serverType.id, tenant.permissions)

            healthService.latest(server.server.id) shouldBe null

            // A server provisions nothing of its own any more: the machine, its size and the roles
            // applied to it belong to the deployment that runs on it, so the server's own job only
            // reports the row as ok and there is no pending/apply cycle to wait through. What a
            // deployment does to a real machine - ansible running, its events landing in the
            // activity log - is covered by JavaSpringServiceIntegrationTest.
            // Two minutes rather than one: the common role installs syft on a machine that has
            // none, which is a download and an unpack the first apply of a machine now waits
            // through. One minute was the time this took before that, with nothing to spare.
            await withPollInterval (ofSeconds(1)) atMost (ofMinutes(2)) until {
                val status = statusService.latest(server.server.id, ServerStatus::class)?.status
                println("${server.server.logText()}: $status")
                status == ServerStatus.idle
            }
        }
    }
