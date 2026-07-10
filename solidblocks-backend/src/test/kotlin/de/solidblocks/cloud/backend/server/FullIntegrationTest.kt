package de.solidblocks.cloud.backend.server

import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.backend.health.EntityHealthService
import de.solidblocks.cloud.backend.jobs.JobCleanupExtension
import de.solidblocks.cloud.backend.provider.ProviderService
import de.solidblocks.cloud.backend.servertype.ServerTypeService
import de.solidblocks.cloud.backend.status.EntityStatusService
import de.solidblocks.cloud.backend.tenant.TenantsService
import de.solidblocks.cloud.model.entities.ProviderName
import de.solidblocks.cloud.model.entities.logText
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.servertypes.DiskType
import de.solidblocks.cloud.model.status.EntityStatus
import de.solidblocks.cloud.model.tenants.TenantEntity
import de.solidblocks.provider.libvirt.LibvirtCleanupExtension
import io.kotest.matchers.shouldBe
import org.awaitility.kotlin.atMost
import org.awaitility.kotlin.await
import org.awaitility.kotlin.until
import org.awaitility.kotlin.withPollInterval
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.ActiveProfiles
import java.time.Duration.ofMinutes
import java.time.Duration.ofSeconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration

@SpringBootTest(
    classes = [
        BackendServiceTestConfiguration::class,
    ],
)
@ActiveProfiles("test")
@ExtendWith(JobCleanupExtension::class, ModelTestbedExtension::class, LibvirtCleanupExtension::class)
class FullIntegrationTest
    @Autowired
    constructor(
        private val serversService: ServersService,
        private val serverTypeService: ServerTypeService,
        private val providerService: ProviderService,
        private val healthService: EntityHealthService,
        private val statusService: EntityStatusService,
        @Autowired private val tenantsService: TenantsService,
    ) {
        private fun permissions(tenant: TenantEntity) = ResourcePermissions.tenantPermissions(tenant.name)

        private fun seedServerType(name: String) {
            providerService.getByName(ProviderName("libvirt"), adminPermissions())
                ?: providerService.create("libvirt", "libvirt", adminPermissions())
            serverTypeService.create(name, "libvirt", 2, 4096, 40, DiskType.SSD.literal, adminPermissions())
        }

        @Test
        fun `server creation provisioning flow`(modelTestbed: ModelTestbed) {
            val tenant = tenantsService.create(randomName("tenant"), adminPermissions())

            await withPollInterval (ofSeconds(1)) atMost (20.seconds.toJavaDuration()) until {
                val status = statusService.latest(tenant.id)?.status
                println("${tenant.logText()}: $status")
                status == EntityStatus.ok
            }
            await withPollInterval (ofSeconds(1)) atMost (20.seconds.toJavaDuration()) until
                {
                    val status = statusService.latest(tenant.environments.single().id)?.status
                    println("${tenant.environments.single().logText()}: $status")
                    status == EntityStatus.ok
                }

            seedServerType("cx21")

            val server = serversService.create(tenant.id, "web-1", "cx21", permissions(tenant))

            healthService.latest(server.server.id) shouldBe null

            await withPollInterval (ofSeconds(1)) atMost (ofMinutes(1)) until {
                val status = statusService.latest(server.server.id)?.status
                println("${server.server.logText()}: $status")
                status == EntityStatus.applyPending
            }

            await withPollInterval (ofSeconds(1)) atMost (ofMinutes(1)) until {
                val status = statusService.latest(server.server.id)?.status
                println("${server.server.logText()}: $status")
                status == EntityStatus.ok
            }

            // await withPollInterval (ofSeconds(1)) atMost (ofMinutes(5)) until {
            await until {
                healthService.latest(server.server.id)?.status == HealthStatus.healthy
            }
        }
    }
