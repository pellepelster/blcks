package de.solidblocks.cloud.controller.tenant

import de.solidblocks.base.entities.TenantName
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.backend.health.EntityHealthService
import de.solidblocks.cloud.backend.status.EntityStatusService
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.tenant.register.TenantProvisioner
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.controller.testsupport.seedOkStatus
import de.solidblocks.cloud.controller.testsupport.tenantPrincipal
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.status.StatusTone
import de.solidblocks.cloud.model.tenants.TenantEntity
import de.solidblocks.cloud.model.tenants.TenantStatus
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.util.UUID

@BackendServiceTest
@DisableJobs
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

        @Test
        fun `getTenantStatus returns latest status and health for the current tenant`() {
            val tenant = provisionTenant()
            seedOkStatus(entityStatusService, entityHealthService, tenant, TenantStatus.idle)

            val response = controller.status(tenantPrincipal(tenant))

            response.status shouldBe TenantStatus.idle
            response.statusTone shouldBe StatusTone.ok
            response.health shouldBe HealthStatus.healthy.name
            response.statusTimestamp.shouldNotBeNull()
        }

        @Test
        fun `getTenantStatus defaults to unknown status and health for a fresh tenant`() {
            val tenant = provisionTenant()

            val response = controller.status(tenantPrincipal(tenant))

            response.status shouldBe TenantStatus.unknown
            response.statusTone shouldBe StatusTone.unknown
            response.health shouldBe HealthStatus.unknown.name
            response.statusTimestamp shouldBe null
        }

        @Test
        fun `getTenantStatus is scoped to the principal's tenant`() {
            val tenantA = provisionTenant()
            val tenantB = provisionTenant()
            seedOkStatus(entityStatusService, entityHealthService, tenantB, TenantStatus.idle)

            val response = controller.status(tenantPrincipal(tenantA))

            response.status shouldBe TenantStatus.unknown
            response.health shouldBe HealthStatus.unknown.name
        }
    }
