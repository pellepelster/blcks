package de.solidblocks.backend.service

import de.solidblocks.backend.BackendModelTestConfiguration
import de.solidblocks.backend.environment.EnvironmentService
import de.solidblocks.backend.register.TenantProvisioner
import de.solidblocks.backend.resourcegroup.ResourceGroupService
import de.solidblocks.backend.resourcegroup.ResourceGroupService.Companion.DEFAULT_RESOURCE_GROUP_NAME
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
    ],
)
class ServiceServiceTest
    @Autowired
    constructor(
        private val serviceService: ServiceService,
        private val tenantProvisioner: TenantProvisioner,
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

        private fun provisionTenant(): TenantName {
            val name = "t-" + UUID.randomUUID().toString().replace("-", "")
            tenantProvisioner.provision(name, UUID.randomUUID().toString())
            return TenantName(name)
        }

        private fun permissions(tenant: TenantName) = ResourcePermissions.tenantPermissions(tenant)

        @Test
        fun `create attaches the service to the tenant's default resource group`() {
            val tenant = provisionTenant()

            val service = serviceService.create(tenant, "my-service", permissions(tenant))

            service.name shouldBe ServiceName("my-service")
            service.type shouldBe ServiceService.DEFAULT_SERVICE_TYPE
            service.resourceGroup.name shouldBe ResourceGroupName(DEFAULT_RESOURCE_GROUP_NAME)
        }

        @Test
        fun `list returns the tenant's services`() {
            val tenant = provisionTenant()
            serviceService.create(tenant, "service-a", permissions(tenant))
            serviceService.create(tenant, "service-b", permissions(tenant))

            serviceService.list(tenant, permissions(tenant)) shouldHaveSize 2
        }

        @Test
        fun `get returns the service by id`() {
            val tenant = provisionTenant()
            val created = serviceService.create(tenant, "my-service", permissions(tenant))

            serviceService.get(created.id, permissions(tenant))?.id shouldBe created.id
            serviceService.get(ServiceId(UUID.randomUUID()), permissions(tenant)).shouldBeNull()
        }

        @Test
        fun `list is scoped to the caller's tenant`() {
            val tenantA = provisionTenant()
            val tenantB = provisionTenant()
            serviceService.create(tenantA, "service-a", permissions(tenantA))
            serviceService.create(tenantB, "service-b", permissions(tenantB))

            serviceService.list(tenantA, permissions(tenantA)) shouldHaveSize 1
        }
    }
