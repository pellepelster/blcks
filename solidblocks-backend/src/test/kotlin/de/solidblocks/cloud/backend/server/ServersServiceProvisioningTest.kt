package de.solidblocks.cloud.backend.server

import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.backend.BackendTestConfiguration
import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.backend.health.EntityHealthService
import de.solidblocks.cloud.backend.jobs.JobManager
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.backend.provider.ProviderService
import de.solidblocks.cloud.backend.register.TenantProvisioner
import de.solidblocks.cloud.backend.resourcegroup.ResourceGroupService
import de.solidblocks.cloud.backend.secret.SecretService
import de.solidblocks.cloud.backend.servertype.ServerTypeService
import de.solidblocks.cloud.backend.status.EntityStatusService
import de.solidblocks.cloud.backend.tenant.TenantsService
import de.solidblocks.cloud.backend.user.UserService
import de.solidblocks.cloud.model.entities.ProviderName
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.servertypes.DiskType
import de.solidblocks.cloud.model.status.EntityStatus
import de.solidblocks.cloud.model.tenants.TenantEntity
import io.kotest.matchers.shouldBe
import org.awaitility.kotlin.atMost
import org.awaitility.kotlin.await
import org.awaitility.kotlin.until
import org.awaitility.kotlin.untilNotNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import java.time.Duration.ofMinutes
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

@SpringBootTest(
    classes = [
        BackendTestConfiguration::class,
        TenantsService::class,
        ResourceGroupService::class,
        EnvironmentService::class,
        SecretService::class,
        EntityHealthService::class,
        EntityStatusService::class,
        ProviderService::class,
        ServerTypeService::class,
        JobManager::class,
        ServersService::class,
        UserService::class,
        ActivityLogService::class,
        TenantProvisioner::class,
    ],
)
@ExtendWith(ModelTestbedExtension::class)
class ServersServiceProvisioningTest
@Autowired
constructor(
    private val serversService: ServersService,
    private val serverTypeService: ServerTypeService,
    private val providerService: ProviderService,
    private val healthService: EntityHealthService,
    private val statusService: EntityStatusService,
) {
    private fun permissions(tenant: TenantEntity) = ResourcePermissions.tenantPermissions(tenant.name)

    private fun seedServerType(name: String) {
        providerService.getByName(ProviderName("libvirt"), adminPermissions())
            ?: providerService.create("libvirt", "libvirt", adminPermissions())
        serverTypeService.create(name, "libvirt", 2, 4096, 40, DiskType.SSD.literal, adminPermissions())
    }

    @Test
    fun `server creation provisioning flow`(modelTestbed: ModelTestbed) {
        val fixture = modelTestbed.tenantFixture()
        seedServerType("cx21")

        val server = serversService.create(fixture.tenant.id, "web-1", "cx21", permissions(fixture.tenant))

        healthService.latest(server.server.id) shouldBe null

        val latestHealth = await untilNotNull { healthService.latest(server.server.id) }
        latestHealth.status shouldBe HealthStatus.unknown

        await atMost(ofMinutes(5)) until { statusService.latest(server.server.id)?.status == EntityStatus.applyPending }

    }
}
