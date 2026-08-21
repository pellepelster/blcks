package de.solidblocks.cloud.controller.tenant

import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.backend.health.EntityHealthService
import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import de.solidblocks.cloud.backend.status.EntityStatusService
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.tenant.register.TenantProvisioner
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.status.StatusTone
import de.solidblocks.cloud.model.tenants.TenantEntity
import de.solidblocks.cloud.model.tenants.TenantStatus
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import java.util.UUID

@SpringBootTest(
    classes = [
        BackendServiceTestConfiguration::class,
    ],
)
@DisableJobs
@ExtendWith(ModelTestbedExtension::class)
class TenantsControllerStatusTest
    @Autowired
    constructor(
        private val tenantService: TenantService,
        private val entityStatusService: EntityStatusService,
        private val entityHealthService: EntityHealthService,
        private val tenantProvisioner: TenantProvisioner,
    ) {
        private val controller = TenantsController(tenantService, entityStatusService)

        private fun provisionTenant(): TenantEntity {
            val name = randomName("tenant")
            tenantProvisioner.provision(name, UUID.randomUUID().toString())
            return tenantService.getByName(TenantName(name), adminPermissions())!!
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
            entityStatusService.updateStatus(tenant, TenantStatus.ok)
            entityHealthService.updateStatus(tenant.id, HealthStatus.healthy)

            val response = controller.status(principal(tenant))

            response.status shouldBe TenantStatus.ok
            response.statusTone shouldBe StatusTone.ok
            response.health shouldBe HealthStatus.healthy.name
            response.statusTimestamp.shouldNotBeNull()
        }

        @Test
        fun `getTenantStatus defaults to unknown status and health for a fresh tenant`() {
            val tenant = provisionTenant()

            val response = controller.status(principal(tenant))

            response.status shouldBe TenantStatus.unknown
            response.statusTone shouldBe StatusTone.unknown
            response.health shouldBe HealthStatus.unknown.name
            response.statusTimestamp shouldBe null
        }

        @Test
        fun `getTenantStatus is scoped to the principal's tenant`() {
            val tenantA = provisionTenant()
            val tenantB = provisionTenant()
            entityStatusService.updateStatus(tenantB, TenantStatus.ok)
            entityHealthService.updateStatus(tenantB.id, HealthStatus.healthy)

            val response = controller.status(principal(tenantA))

            response.status shouldBe TenantStatus.unknown
            response.health shouldBe HealthStatus.unknown.name
        }
    }
