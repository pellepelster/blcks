package de.solidblocks.backend.service

import de.solidblocks.backend.BackendModelTestConfiguration
import de.solidblocks.backend.environment.EnvironmentService
import de.solidblocks.backend.register.TenantProvisioner
import de.solidblocks.backend.resourcegroup.ResourceGroupService
import de.solidblocks.backend.resourcegroup.ResourceGroupService.Companion.DEFAULT_RESOURCE_GROUP_NAME
import de.solidblocks.backend.security.SolidblocksJwtAuthenticationConverter
import de.solidblocks.backend.tenant.TenantService
import de.solidblocks.backend.user.UserService
import de.solidblocks.model.db.tables.references.DEPLOYMENTS
import de.solidblocks.model.db.tables.references.ENVIRONMENTS
import de.solidblocks.model.db.tables.references.RESOURCE_GROUPS
import de.solidblocks.model.db.tables.references.SERVICES
import de.solidblocks.model.db.tables.references.TENANTS
import de.solidblocks.model.db.tables.references.USERS
import de.solidblocks.model.entities.ResourceGroupName
import de.solidblocks.model.entities.ServiceId
import de.solidblocks.model.entities.ServiceName
import de.solidblocks.model.entities.TenantName
import de.solidblocks.model.resources.ResourcePermissions
import de.solidblocks.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.model.tenants.TenantEntity
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.jooq.DSLContext
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import java.util.UUID

@SpringBootTest(
    classes = [
        BackendModelTestConfiguration::class,
        UserService::class,
        TenantService::class,
        ResourceGroupService::class,
        EnvironmentService::class,
        ServiceService::class,
        TenantProvisioner::class,
        SolidblocksJwtAuthenticationConverter::class,
    ],
)
class ServiceServiceTest
    @Autowired
    constructor(
        private val serviceService: ServiceService,
        private val tenantProvisioner: TenantProvisioner,
        private val tenantService: TenantService,
        private val dsl: DSLContext,
    ) {
        @BeforeEach
        fun clean() {
            dsl.deleteFrom(DEPLOYMENTS).execute()
            dsl.deleteFrom(SERVICES).execute()
            dsl.deleteFrom(ENVIRONMENTS).execute()
            dsl.deleteFrom(RESOURCE_GROUPS).execute()
            dsl.deleteFrom(TENANTS).execute()
            dsl.deleteFrom(USERS).execute()
        }

        private fun provisionTenant(): TenantEntity {
            val name = "t-" + UUID.randomUUID().toString().replace("-", "")
            tenantProvisioner.provision(name, UUID.randomUUID().toString())
            return tenantService.getByName(TenantName(name), adminPermissions())!!
        }

        private fun permissions(tenant: TenantEntity) = ResourcePermissions.tenantPermissions(tenant.name)

        @Test
        fun `create attaches the service to the tenant's default resource group`() {
            val tenant = provisionTenant()

            val service = serviceService.create(tenant.id, "my-service", permissions(tenant))

            service.name shouldBe ServiceName("my-service")
            service.type shouldBe ServiceService.DEFAULT_SERVICE_TYPE
            service.resourceGroup.name shouldBe ResourceGroupName(DEFAULT_RESOURCE_GROUP_NAME)
        }

        @Test
        fun `createFromWizard creates a service of the given type in the default resource group`() {
            val tenant = provisionTenant()
            val configuration = mapOf("page1" to mapOf("basic" to mapOf("name" to mapOf("value" to "pg"))))

            val service =
                serviceService.createFromWizard(tenant.id, "postgresql", "pg", configuration, permissions(tenant))

            service.name shouldBe ServiceName("pg")
            service.type shouldBe "postgresql"
            service.resourceGroup.name shouldBe ResourceGroupName(DEFAULT_RESOURCE_GROUP_NAME)
        }

        @Test
        fun `list returns the tenant's services`() {
            val tenant = provisionTenant()
            serviceService.create(tenant.id, "service-a", permissions(tenant))
            serviceService.create(tenant.id, "service-b", permissions(tenant))

            serviceService.list(tenant.id, permissions(tenant)) shouldHaveSize 2
        }

        @Test
        fun `get returns the service by id`() {
            val tenant = provisionTenant()
            val created = serviceService.create(tenant.id, "my-service", permissions(tenant))

            serviceService.get(created.id, permissions(tenant))?.id shouldBe created.id
            serviceService.get(ServiceId(UUID.randomUUID()), permissions(tenant)).shouldBeNull()
        }

        @Test
        fun `getConfiguration returns the configuration stored by the wizard`() {
            val tenant = provisionTenant()
            val configuration = mapOf("page1" to mapOf("basic" to mapOf("name" to mapOf("value" to "pg"))))
            val service =
                serviceService.createFromWizard(tenant.id, "postgresql", "pg", configuration, permissions(tenant))

            serviceService.getConfiguration(service.id, permissions(tenant)) shouldBe configuration
            serviceService.getConfiguration(ServiceId(UUID.randomUUID()), permissions(tenant)).shouldBeNull()
        }

        @Test
        fun `update persists the given configuration`() {
            val tenant = provisionTenant()
            val service = serviceService.create(tenant.id, "my-service", permissions(tenant))
            val configuration = mapOf("general" to mapOf("basic" to mapOf("name" to mapOf("value" to "edited"))))

            serviceService.update(service.id, "edited", configuration, permissions(tenant))

            serviceService.getConfiguration(service.id, permissions(tenant)) shouldBe configuration
        }

        @Test
        fun `update renames the service`() {
            val tenant = provisionTenant()
            val created = serviceService.create(tenant.id, "my-service", permissions(tenant))

            val updated = serviceService.update(created.id, "renamed-service", permissions(tenant))

            updated?.id shouldBe created.id
            updated?.name shouldBe ServiceName("renamed-service")
            serviceService.get(created.id, permissions(tenant))?.name shouldBe ServiceName("renamed-service")
        }

        @Test
        fun `update returns null for an unknown service`() {
            val tenant = provisionTenant()

            serviceService.update(ServiceId(UUID.randomUUID()), "renamed-service", permissions(tenant)).shouldBeNull()
        }

        @Test
        fun `update does not affect another tenant's service`() {
            val tenantA = provisionTenant()
            val tenantB = provisionTenant()
            val service = serviceService.create(tenantA.id, "service-a", permissions(tenantA))

            serviceService.update(service.id, "hijacked", permissions(tenantB)).shouldBeNull()
            serviceService.get(service.id, permissions(tenantA))?.name shouldBe ServiceName("service-a")
        }

        @Test
        fun `list is scoped to the caller's tenant`() {
            val tenantA = provisionTenant()
            val tenantB = provisionTenant()
            serviceService.create(tenantA.id, "service-a", permissions(tenantA))
            serviceService.create(tenantB.id, "service-b", permissions(tenantB))

            serviceService.list(tenantA.id, permissions(tenantA)) shouldHaveSize 1
        }
    }
