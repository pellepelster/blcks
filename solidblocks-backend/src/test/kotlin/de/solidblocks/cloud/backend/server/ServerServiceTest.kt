package de.solidblocks.cloud.backend.server

import de.solidblocks.cloud.backend.BackendModelTestConfiguration
import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.backend.jobs.JobManager
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.backend.provider.ProviderService
import de.solidblocks.cloud.backend.register.TenantProvisioner
import de.solidblocks.cloud.backend.resourcegroup.ResourceGroupService
import de.solidblocks.cloud.backend.security.SolidblocksJwtAuthenticationConverter
import de.solidblocks.cloud.backend.servertype.ServerTypeService
import de.solidblocks.cloud.backend.tenant.TenantsService
import de.solidblocks.cloud.backend.user.UserService
import de.solidblocks.cloud.model.db.tables.references.ACTIVITY_LOG
import de.solidblocks.cloud.model.db.tables.references.DEPLOYMENTS
import de.solidblocks.cloud.model.db.tables.references.ENVIRONMENTS
import de.solidblocks.cloud.model.db.tables.references.PROVIDERS
import de.solidblocks.cloud.model.db.tables.references.RESOURCE_GROUPS
import de.solidblocks.cloud.model.db.tables.references.SERVERS
import de.solidblocks.cloud.model.db.tables.references.SERVER_TYPES
import de.solidblocks.cloud.model.db.tables.references.TENANTS
import de.solidblocks.cloud.model.db.tables.references.USERS
import de.solidblocks.cloud.model.entities.ProviderName
import de.solidblocks.cloud.model.entities.ServerTypeName
import de.solidblocks.cloud.model.entities.TenantName
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.servers.ServerStatus
import de.solidblocks.cloud.model.servertypes.DiskType
import de.solidblocks.cloud.model.tenants.TenantEntity
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldHaveSize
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
        TenantsService::class,
        JobManager::class,
        ResourceGroupService::class,
        EnvironmentService::class,
        ProviderService::class,
        ServerTypeService::class,
        ServerService::class,
        ActivityLogService::class,
        TenantProvisioner::class,
        SolidblocksJwtAuthenticationConverter::class,
    ],
)
class ServerServiceTest
    @Autowired
    constructor(
        private val serverService: ServerService,
        private val serverTypeService: ServerTypeService,
        private val providerService: ProviderService,
        private val environmentService: EnvironmentService,
        private val tenantProvisioner: TenantProvisioner,
        private val tenantsService: TenantsService,
        private val dsl: DSLContext,
    ) {
        @BeforeEach
        fun clean() {
            dsl.deleteFrom(ACTIVITY_LOG).execute()
            dsl.deleteFrom(SERVERS).execute()
            dsl.deleteFrom(SERVER_TYPES).execute()
            dsl.deleteFrom(PROVIDERS).execute()
            dsl.deleteFrom(DEPLOYMENTS).execute()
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

        private fun seedServerType(name: String) {
            providerService.getByName(ProviderName("libvirt"), adminPermissions())
                ?: providerService.create("libvirt", "libvirt", adminPermissions())
            serverTypeService.create(name, "libvirt", 2, 4096, 40, DiskType.SSD.literal, adminPermissions())
        }

        @Test
        fun `create provisions a server from the server type in the tenant's default environment`() {
            val tenant = provisionTenant()
            seedServerType("cx21")

            val view = serverService.create(tenant.id, "web-1", "cx21", permissions(tenant))

            view.server.name shouldBe "web-1"
            view.serverType.name shouldBe ServerTypeName("cx21")
            view.server.tenant shouldBe tenant.id
            view.server.environment shouldBe environmentService.getDefault(tenant.id, permissions(tenant))!!.id
            view.server.serverStatus shouldBe ServerStatus.UNKNOWN
        }

        @Test
        fun `create rejects an unknown server type`() {
            val tenant = provisionTenant()

            shouldThrow<IllegalArgumentException> {
                serverService.create(tenant.id, "web-1", "does-not-exist", permissions(tenant))
            }

            serverService.list(tenant.id, permissions(tenant)) shouldHaveSize 0
        }

        @Test
        fun `list returns only the caller's tenant servers enriched with the server type`() {
            val tenantA = provisionTenant()
            val tenantB = provisionTenant()
            seedServerType("cx21")
            serverService.create(tenantA.id, "web-a", "cx21", permissions(tenantA))
            serverService.create(tenantB.id, "web-b", "cx21", permissions(tenantB))

            val servers = serverService.list(tenantA.id, permissions(tenantA))

            servers shouldHaveSize 1
            servers.single().serverType.cpus shouldBe 2
            servers
                .single()
                .serverType.provider.type shouldBe "libvirt"
        }
    }
