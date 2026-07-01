package de.solidblocks.cloud.model

import de.solidblocks.cloud.model.db.tables.references.*
import de.solidblocks.cloud.model.entities.EnvironmentId
import de.solidblocks.cloud.model.entities.ResourceGroupId
import de.solidblocks.cloud.model.entities.ServerId
import de.solidblocks.cloud.model.entities.ServiceId
import de.solidblocks.cloud.model.entities.TenantId
import de.solidblocks.cloud.model.environments.EnvironmentsRepository
import de.solidblocks.cloud.model.providers.ProvidersRepository
import de.solidblocks.cloud.model.resourcegroups.ResourceGroupsRepository
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.servers.ServersRepository
import de.solidblocks.cloud.model.servertypes.DiskType
import de.solidblocks.cloud.model.servertypes.ServerTypesRepository
import de.solidblocks.cloud.model.services.ServicesRepository
import de.solidblocks.cloud.model.tenants.TenantsRepository
import org.jooq.DSLContext
import org.jooq.Table
import org.junit.jupiter.api.BeforeEach
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.ApplicationContext
import java.util.*

@SpringBootTest(classes = [ModelTestConfiguration::class])
abstract class ModelRepositoryTest(
    applicationContext: ApplicationContext,
) {
    val dsl = applicationContext.getBean(DSLContext::class.java)
    val servicesRepository = applicationContext.getBean(ServicesRepository::class.java)
    val environmentsRepository = applicationContext.getBean(EnvironmentsRepository::class.java)
    val resourceGroupsRepository = applicationContext.getBean(ResourceGroupsRepository::class.java)
    val tenantsRepository = applicationContext.getBean(TenantsRepository::class.java)
    val serversRepository = applicationContext.getBean(ServersRepository::class.java)
    val serverTypesRepository = applicationContext.getBean(ServerTypesRepository::class.java)
    val providersRepository = applicationContext.getBean(ProvidersRepository::class.java)

    @BeforeEach
    fun cleanAllTables() {
        TABLES_IN_DELETION_ORDER.forEach { dsl.deleteFrom(it).execute() }
    }

    companion object {
        // Children before parents so a delete is never blocked by a foreign key.
        private val TABLES_IN_DELETION_ORDER: List<Table<*>> =
            listOf(
                ACTIVITY_LOG,
                SERVICE_LINK_VARIABLES,
                SERVICE_LINKS,
                DEPLOYMENTS,
                SERVERS,
                SERVICES,
                SERVER_TYPES,
                ENVIRONMENTS,
                RESOURCE_GROUPS,
                USERS,
                ENTITY_STATUS,
                ENTITY_HEALTH,
                CONFIGURATION_VALUES,
                PROVIDERS,
                TENANTS,
                SHEDLOCK,
            )
    }

    data class ServiceFixture(
        val tenant: TenantId,
        val environment: EnvironmentId,
        val resourceGroup: ResourceGroupId,
        val server: ServerId,
        val service: ServiceId,
    )

    fun serviceFixture(): ServiceFixture {
        val tenant = tenantsRepository.create(randomName(), adminPermissions())
        val resourceGroup = resourceGroupsRepository.create(tenant.id, randomName(), adminPermissions())
        val service = servicesRepository.create(resourceGroup.id, randomName(), "docker", adminPermissions())
        val provider = providersRepository.create("libvirt", "libvirt", adminPermissions())
        val serverType = serverTypesRepository.create("type1", provider.id, 1, 2, 16, DiskType.SSD, adminPermissions())

        val environment =
            environmentsRepository.create(
                tenant = tenant.id,
                name = randomName(),
                sshPrivateKey = "private",
                sshPublicKey = "public",
                publicDefault = false,
                permissions = adminPermissions(),
            )

        val server = serversRepository.create(serverType.id, "test-server", tenant.id, environment.id, adminPermissions())

        return ServiceFixture(tenant.id, environment.id, resourceGroup.id, server.id, service.id)
    }

}

fun randomName() = "a-" + UUID.randomUUID().toString().replace("-", "")
