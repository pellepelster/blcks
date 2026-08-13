package de.solidblocks.cloud.backend.service

import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.backend.BackendServiceTestConfiguration
import de.solidblocks.cloud.backend.health.EntityHealthService
import de.solidblocks.cloud.backend.jobs.DisableJobs
import de.solidblocks.cloud.backend.register.TenantProvisioner
import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import de.solidblocks.cloud.backend.status.EntityStatusService
import de.solidblocks.cloud.backend.tenant.TenantsService
import de.solidblocks.cloud.model.entities.TenantName
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.services.ServiceStatus
import de.solidblocks.cloud.model.status.StatusTone
import de.solidblocks.cloud.model.tenants.TenantEntity
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.HttpStatus
import org.springframework.web.server.ResponseStatusException
import java.util.UUID

@SpringBootTest(
    classes = [
        BackendServiceTestConfiguration::class,
    ],
)
@DisableJobs
@ExtendWith(ModelTestbedExtension::class)
class ServicesControllerStatusTest
    @Autowired
    constructor(
        private val servicesService: ServicesService,
        private val serviceManagerRegistry: ServiceManagerRegistry,
        private val entityStatusService: EntityStatusService,
        private val entityHealthService: EntityHealthService,
        private val tenantProvisioner: TenantProvisioner,
        private val tenantsService: TenantsService,
    ) {
        private val controller = ServicesController(servicesService, serviceManagerRegistry, entityStatusService)

        private fun provisionTenant(): TenantEntity {
            val name = randomName("tenant")
            tenantProvisioner.provision(name, UUID.randomUUID().toString())
            return tenantsService.getByName(TenantName(name), adminPermissions())!!
        }

        private fun permissions(tenant: TenantEntity) = ResourcePermissions.tenantPermissions(tenant.name)

        private fun principal(tenant: TenantEntity) =
            SolidblocksJwtPrincipal(
                subject = UUID.randomUUID().toString(),
                email = "actor@blcks.local",
                groups = listOf("/${tenant.name.name}"),
                tenant = tenant.id,
                tenantName = tenant.name,
            )

        private fun pagesService(
            tenant: TenantEntity,
            name: String,
        ) = servicesService.createFromWizard(tenant.id, "pages", name, emptyMap(), permissions(tenant))

        @Test
        fun `getServiceStatus returns latest status and health for an owned service`() {
            val tenant = provisionTenant()
            val service = pagesService(tenant, "my-service")
            entityStatusService.updateStatus(service, ServiceStatus.ok)
            entityHealthService.updateStatus(service.id, HealthStatus.healthy)

            val response = controller.status(principal(tenant), service.id.uuid)

            response.status shouldBe ServiceStatus.ok
            response.statusTone shouldBe StatusTone.ok
            response.health shouldBe HealthStatus.healthy.name
            response.statusTimestamp.shouldNotBeNull()
        }

        @Test
        fun `getServiceStatus defaults to unknown status and health for a fresh service`() {
            val tenant = provisionTenant()
            val service = pagesService(tenant, "my-service")

            val response = controller.status(principal(tenant), service.id.uuid)

            response.status shouldBe ServiceStatus.unknown
            response.statusTone shouldBe StatusTone.unknown
            response.health shouldBe HealthStatus.unknown.name
            response.statusTimestamp shouldBe null
        }

        @Test
        fun `getServiceStatus returns 404 for an unknown id`() {
            val tenant = provisionTenant()

            val exception =
                shouldThrow<ResponseStatusException> { controller.status(principal(tenant), UUID.randomUUID()) }
            exception.statusCode shouldBe HttpStatus.NOT_FOUND
        }

        @Test
        fun `getServiceStatus returns 404 for another tenant's service`() {
            val tenantA = provisionTenant()
            val tenantB = provisionTenant()
            val service = pagesService(tenantA, "service-a")

            val exception =
                shouldThrow<ResponseStatusException> { controller.status(principal(tenantB), service.id.uuid) }
            exception.statusCode shouldBe HttpStatus.NOT_FOUND
        }
    }
