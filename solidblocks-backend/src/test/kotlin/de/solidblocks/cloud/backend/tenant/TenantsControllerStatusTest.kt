package de.solidblocks.cloud.backend.tenant

import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.backend.BackendTestConfiguration
import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.backend.health.EntityHealthService
import de.solidblocks.cloud.backend.jobs.JobManager
import de.solidblocks.cloud.backend.jobs.JobsContextConfiguration
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.backend.register.TenantProvisioner
import de.solidblocks.cloud.backend.resourcegroup.ResourceGroupService
import de.solidblocks.cloud.backend.secret.SecretService
import de.solidblocks.cloud.backend.security.SolidblocksJwtAuthenticationConverter
import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import de.solidblocks.cloud.backend.status.EntityStatusService
import de.solidblocks.cloud.backend.user.UserService
import de.solidblocks.cloud.model.entities.TenantName
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.status.EntityStatus
import de.solidblocks.cloud.model.tenants.TenantEntity
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import java.util.UUID

@SpringBootTest(
    classes = [
        BackendTestConfiguration::class,
        UserService::class,
        ActivityLogService::class,
        TenantsService::class,
        ResourceGroupService::class,
        EnvironmentService::class,
        SecretService::class,
        TenantProvisioner::class,
        SolidblocksJwtAuthenticationConverter::class,
        EntityStatusService::class,
        EntityHealthService::class,
        JobManager::class,
        JobsContextConfiguration::class,
    ],
)
@ExtendWith(ModelTestbedExtension::class)
class TenantsControllerStatusTest
    @Autowired
    constructor(
        private val tenantsService: TenantsService,
        private val entityStatusService: EntityStatusService,
        private val entityHealthService: EntityHealthService,
        private val tenantProvisioner: TenantProvisioner,
    ) {
        private val controller = TenantsController(tenantsService, entityStatusService)

        private fun provisionTenant(): TenantEntity {
            val name = randomName("tenant")
            tenantProvisioner.provision(name, UUID.randomUUID().toString())
            return tenantsService.getByName(TenantName(name), adminPermissions())!!
        }

        private fun principal(tenant: TenantEntity) =
            SolidblocksJwtPrincipal(
                subject = UUID.randomUUID().toString(),
                email = "actor@blcks.local",
                groups = listOf("/${tenant.name.name}"),
                tenant = tenant.id,
                tenantName = tenant.name,
            )

        @Test
        fun `getTenantStatus returns latest status and health for the current tenant`() {
            val tenant = provisionTenant()
            entityStatusService.updateStatus(tenant.id, EntityStatus.ok)
            entityHealthService.updateStatus(tenant.id, HealthStatus.healthy)

            val response = controller.status(principal(tenant))

            response.status shouldBe EntityStatus.ok.name
            response.health shouldBe HealthStatus.healthy.name
            response.statusTimestamp.shouldNotBeNull()
        }

        @Test
        fun `getTenantStatus defaults to unknown status and health for a fresh tenant`() {
            val tenant = provisionTenant()

            val response = controller.status(principal(tenant))

            response.status shouldBe EntityStatus.unknown.name
            response.health shouldBe HealthStatus.unknown.name
            response.statusTimestamp shouldBe null
        }

        @Test
        fun `getTenantStatus is scoped to the principal's tenant`() {
            val tenantA = provisionTenant()
            val tenantB = provisionTenant()
            entityStatusService.updateStatus(tenantB.id, EntityStatus.ok)
            entityHealthService.updateStatus(tenantB.id, HealthStatus.healthy)

            val response = controller.status(principal(tenantA))

            response.status shouldBe EntityStatus.unknown.name
            response.health shouldBe HealthStatus.unknown.name
        }
    }
