package de.solidblocks.cloud.backend.server

import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.backend.health.EntityHealthService
import de.solidblocks.cloud.backend.jobs.JobCleanupExtension
import de.solidblocks.cloud.backend.provider.ProviderService
import de.solidblocks.cloud.backend.servertype.ServerTypeService
import de.solidblocks.cloud.backend.status.EntityStatusService
import de.solidblocks.cloud.backend.tenant.TenantsService
import de.solidblocks.cloud.model.entities.ProviderName
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.servertypes.DiskType
import de.solidblocks.cloud.model.status.EntityStatus
import de.solidblocks.cloud.model.tenants.TenantEntity
import org.awaitility.kotlin.atMost
import org.awaitility.kotlin.await
import org.awaitility.kotlin.until
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration

@SpringBootTest(
    classes = [
        BackendServiceTestConfiguration::class,
    ],
)
@ExtendWith(JobCleanupExtension::class, ModelTestbedExtension::class)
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

        await atMost (20.seconds.toJavaDuration()) until { statusService.latest(tenant.id)?.status == EntityStatus.ok }
        await atMost (20.seconds.toJavaDuration()) until { statusService.latest(tenant.environments.single().id)?.status == EntityStatus.ok }
        /*
        val fixture = modelTestbed.tenantFixture()
        seedServerType("cx21")

        val server = serversService.create(fixture.tenant.id, "web-1", "cx21", permissions(fixture.tenant))

        healthService.latest(server.server.id) shouldBe null

        val latestHealth = await untilNotNull { healthService.latest(server.server.id) }
        latestHealth.status shouldBe HealthStatus.unknown

        await atMost (ofMinutes(5)) until { statusService.latest(server.server.id)?.status == EntityStatus.applyPending }

         */
    }
}
