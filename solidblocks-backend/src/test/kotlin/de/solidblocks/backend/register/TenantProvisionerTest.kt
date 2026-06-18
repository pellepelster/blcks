package de.solidblocks.backend.register

import de.solidblocks.backend.BackendModelTestConfiguration
import de.solidblocks.backend.environment.EnvironmentService
import de.solidblocks.backend.resourcegroup.ResourceGroupService
import de.solidblocks.backend.resourcegroup.ResourceGroupService.Companion.DEFAULT_RESOURCE_GROUP_NAME
import de.solidblocks.backend.security.SolidblocksJwtAuthenticationConverter
import de.solidblocks.backend.service.DockerService
import de.solidblocks.backend.service.PostgresService
import de.solidblocks.backend.service.ServiceManagerRegistry
import de.solidblocks.backend.service.ServicesService
import de.solidblocks.backend.tenant.TenantService
import de.solidblocks.backend.user.UserService
import de.solidblocks.model.db.tables.references.DEPLOYMENTS
import de.solidblocks.model.db.tables.references.ENVIRONMENTS
import de.solidblocks.model.db.tables.references.RESOURCE_GROUPS
import de.solidblocks.model.db.tables.references.SERVICES
import de.solidblocks.model.db.tables.references.TENANTS
import de.solidblocks.model.db.tables.references.USERS
import de.solidblocks.model.entities.ResourceGroupName
import de.solidblocks.model.entities.TenantName
import de.solidblocks.model.resources.ResourcePermissions.Companion.adminPermissions
import io.kotest.matchers.nulls.shouldNotBeNull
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
        ServicesService::class,
        ServiceManagerRegistry::class,
        DockerService::class,
        PostgresService::class,
        TenantProvisioner::class,
        SolidblocksJwtAuthenticationConverter::class,
    ],
)
class TenantProvisionerTest
    @Autowired
    constructor(
        private val tenantProvisioner: TenantProvisioner,
        private val tenantService: TenantService,
        private val resourceGroupService: ResourceGroupService,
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

        @Test
        fun `provision creates a default resource group for the tenant`() {
            val name = "t-" + UUID.randomUUID().toString().replace("-", "")

            tenantProvisioner.provision(name, UUID.randomUUID().toString())

            val tenant = tenantService.getByName(TenantName(name), adminPermissions())
            tenant.shouldNotBeNull()

            val resourceGroup = resourceGroupService.getDefault(tenant.id, adminPermissions())
            resourceGroup.shouldNotBeNull()
            resourceGroup.name shouldBe ResourceGroupName(DEFAULT_RESOURCE_GROUP_NAME)
        }
    }
