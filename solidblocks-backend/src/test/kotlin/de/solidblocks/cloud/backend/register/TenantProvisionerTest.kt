package de.solidblocks.cloud.backend.register

import de.solidblocks.cloud.backend.BackendModelTestConfiguration
import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.backend.jobs.JobManager
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.backend.resourcegroup.ResourceGroupService
import de.solidblocks.cloud.backend.resourcegroup.ResourceGroupService.Companion.DEFAULT_RESOURCE_GROUP_NAME
import de.solidblocks.cloud.backend.security.SolidblocksJwtAuthenticationConverter
import de.solidblocks.cloud.backend.service.DockerService
import de.solidblocks.cloud.backend.service.PostgresService
import de.solidblocks.cloud.backend.service.ServiceManagerRegistry
import de.solidblocks.cloud.backend.service.ServicesService
import de.solidblocks.cloud.backend.tenant.TenantsService
import de.solidblocks.cloud.backend.user.UserService
import de.solidblocks.cloud.model.db.tables.references.ACTIVITY_LOG
import de.solidblocks.cloud.model.db.tables.references.DEPLOYMENTS
import de.solidblocks.cloud.model.db.tables.references.ENVIRONMENTS
import de.solidblocks.cloud.model.db.tables.references.RESOURCE_GROUPS
import de.solidblocks.cloud.model.db.tables.references.SERVICES
import de.solidblocks.cloud.model.db.tables.references.TENANTS
import de.solidblocks.cloud.model.db.tables.references.USERS
import de.solidblocks.cloud.model.entities.ResourceGroupName
import de.solidblocks.cloud.model.entities.TenantName
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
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
        ActivityLogService::class,
        TenantsService::class,
        JobManager::class,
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
        private val tenantsService: TenantsService,
        private val resourceGroupService: ResourceGroupService,
        private val dsl: DSLContext,
    ) {
        @BeforeEach
        fun clean() {
            dsl.deleteFrom(ACTIVITY_LOG).execute()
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

            val tenant = tenantsService.getByName(TenantName(name), adminPermissions())
            tenant.shouldNotBeNull()

            val resourceGroup = resourceGroupService.getDefault(tenant.id, adminPermissions())
            resourceGroup.shouldNotBeNull()
            resourceGroup.name shouldBe ResourceGroupName(DEFAULT_RESOURCE_GROUP_NAME)
        }
    }
