package de.solidblocks.cloud.backend.service

import de.solidblocks.cloud.backend.BackendModelTestConfiguration
import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.backend.health.EntityHealthService
import de.solidblocks.cloud.backend.jobs.JobManager
import de.solidblocks.cloud.backend.jobs.JobsContextConfiguration
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.backend.register.TenantProvisioner
import de.solidblocks.cloud.backend.resourcegroup.ResourceGroupService
import de.solidblocks.cloud.backend.security.SolidblocksJwtAuthenticationConverter
import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import de.solidblocks.cloud.backend.status.EntityStatusService
import de.solidblocks.cloud.backend.tenant.TenantsService
import de.solidblocks.cloud.backend.user.UserService
import de.solidblocks.cloud.model.db.tables.references.ACTIVITY_LOG
import de.solidblocks.cloud.model.db.tables.references.DEPLOYMENTS
import de.solidblocks.cloud.model.db.tables.references.ENTITY_HEALTH
import de.solidblocks.cloud.model.db.tables.references.ENTITY_STATUS
import de.solidblocks.cloud.model.db.tables.references.ENVIRONMENTS
import de.solidblocks.cloud.model.db.tables.references.RESOURCE_GROUPS
import de.solidblocks.cloud.model.db.tables.references.SERVICES
import de.solidblocks.cloud.model.db.tables.references.SERVICE_LINKS
import de.solidblocks.cloud.model.db.tables.references.SERVICE_LINK_VARIABLES
import de.solidblocks.cloud.model.db.tables.references.TENANTS
import de.solidblocks.cloud.model.db.tables.references.USERS
import de.solidblocks.cloud.model.entities.TenantName
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.status.EntityHealthStatus
import de.solidblocks.cloud.model.status.EntityStatus
import de.solidblocks.cloud.model.tenants.TenantEntity
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.jooq.DSLContext
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.HttpStatus
import org.springframework.web.server.ResponseStatusException
import java.util.UUID

@SpringBootTest(
    classes = [
        BackendModelTestConfiguration::class,
        UserService::class,
        ActivityLogService::class,
        TenantsService::class,
        ResourceGroupService::class,
        EnvironmentService::class,
        ServicesService::class,
        ServiceManagerRegistry::class,
        DockerService::class,
        PostgresService::class,
        TenantProvisioner::class,
        SolidblocksJwtAuthenticationConverter::class,
        EntityStatusService::class,
        EntityHealthService::class,
        JobManager::class,
        JobsContextConfiguration::class,
    ],
)
class ServicesControllerStatusTest
    @Autowired
    constructor(
        private val servicesService: ServicesService,
        private val serviceManagerRegistry: ServiceManagerRegistry,
        private val entityStatusService: EntityStatusService,
        private val entityHealthService: EntityHealthService,
        private val tenantProvisioner: TenantProvisioner,
        private val tenantsService: TenantsService,
        private val dsl: DSLContext,
    ) {
        private val controller = ServicesController(servicesService, serviceManagerRegistry, entityStatusService)

        @BeforeEach
        fun clean() {
            dsl.deleteFrom(ENTITY_STATUS).execute()
            dsl.deleteFrom(ENTITY_HEALTH).execute()
            dsl.deleteFrom(ACTIVITY_LOG).execute()
            dsl.deleteFrom(DEPLOYMENTS).execute()
            dsl.deleteFrom(SERVICE_LINK_VARIABLES).execute()
            dsl.deleteFrom(SERVICE_LINKS).execute()
            dsl.deleteFrom(SERVICES).execute()
            dsl.deleteFrom(ENVIRONMENTS).execute()
            dsl.deleteFrom(RESOURCE_GROUPS).execute()
            dsl.deleteFrom(USERS).execute()
            dsl.deleteFrom(TENANTS).execute()
        }

        private fun provisionTenant(): TenantEntity {
            val name = "t-" + UUID.randomUUID().toString().replace("-", "")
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

        private fun dockerService(
            tenant: TenantEntity,
            name: String,
        ) = servicesService.createFromWizard(tenant.id, "docker", name, emptyMap(), emptyList(), permissions(tenant))

        @Test
        fun `getServiceStatus returns latest status and health for an owned service`() {
            val tenant = provisionTenant()
            val service = dockerService(tenant, "my-service")
            entityStatusService.updateStatus(service.id, EntityStatus.ok)
            entityHealthService.updateStatus(service.id, EntityHealthStatus.healthy)

            val response = controller.status(principal(tenant), service.id.uuid)

            response.status shouldBe EntityStatus.ok.name
            response.health shouldBe EntityHealthStatus.healthy.name
            response.statusTimestamp.shouldNotBeNull()
        }

        @Test
        fun `getServiceStatus defaults to unknown status and health for a fresh service`() {
            val tenant = provisionTenant()
            val service = dockerService(tenant, "my-service")

            val response = controller.status(principal(tenant), service.id.uuid)

            response.status shouldBe EntityStatus.unknown.name
            response.health shouldBe EntityHealthStatus.unknown.name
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
            val service = dockerService(tenantA, "service-a")

            val exception =
                shouldThrow<ResponseStatusException> { controller.status(principal(tenantB), service.id.uuid) }
            exception.statusCode shouldBe HttpStatus.NOT_FOUND
        }
    }
