package de.solidblocks.cloud.backend.deployment

import de.solidblocks.cloud.backend.BackendModelTestConfiguration
import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.backend.provider.ProviderService
import de.solidblocks.cloud.backend.resourcegroup.ResourceGroupService
import de.solidblocks.cloud.backend.server.ServerService
import de.solidblocks.cloud.backend.servertype.ServerTypeService
import de.solidblocks.cloud.backend.service.DockerService
import de.solidblocks.cloud.backend.service.PostgresService
import de.solidblocks.cloud.backend.service.ServiceManagerRegistry
import de.solidblocks.cloud.backend.service.ServicesService
import de.solidblocks.cloud.backend.user.UserService
import de.solidblocks.cloud.model.db.tables.references.CONFIGURATION_VALUES
import de.solidblocks.cloud.model.db.tables.references.DEPLOYMENTS
import de.solidblocks.cloud.model.db.tables.references.ENVIRONMENTS
import de.solidblocks.cloud.model.db.tables.references.PROVIDERS
import de.solidblocks.cloud.model.db.tables.references.RESOURCE_GROUPS
import de.solidblocks.cloud.model.db.tables.references.SERVERS
import de.solidblocks.cloud.model.db.tables.references.SERVER_TYPES
import de.solidblocks.cloud.model.db.tables.references.SERVICES
import de.solidblocks.cloud.model.db.tables.references.TENANTS
import de.solidblocks.cloud.model.entities.EnvironmentId
import de.solidblocks.cloud.model.entities.ServerId
import de.solidblocks.cloud.model.entities.ServiceId
import de.solidblocks.cloud.model.environments.EnvironmentsRepository
import de.solidblocks.cloud.model.providers.ProvidersRepository
import de.solidblocks.cloud.model.resourcegroups.ResourceGroupsRepository
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.servers.ServersRepository
import de.solidblocks.cloud.model.servertypes.DiskType
import de.solidblocks.cloud.model.servertypes.ServerTypesRepository
import de.solidblocks.cloud.model.services.ServicesRepository
import de.solidblocks.cloud.model.tenants.TenantsRepository
import io.kotest.assertions.throwables.shouldThrow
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
        ActivityLogService::class,
        ResourceGroupService::class,
        EnvironmentService::class,
        ServicesService::class,
        ServiceManagerRegistry::class,
        DockerService::class,
        PostgresService::class,
        ProviderService::class,
        ServerTypeService::class,
        ServerService::class,
        DeploymentService::class,
    ],
)
class DeploymentServiceTest
    @Autowired
    constructor(
        private val deploymentService: DeploymentService,
        private val servicesRepository: ServicesRepository,
        private val serversRepository: ServersRepository,
        private val serverTypesRepository: ServerTypesRepository,
        private val providersRepository: ProvidersRepository,
        private val environmentsRepository: EnvironmentsRepository,
        private val resourceGroupsRepository: ResourceGroupsRepository,
        private val tenantsRepository: TenantsRepository,
        private val dsl: DSLContext,
    ) {
        @BeforeEach
        fun clean() {
            dsl.deleteFrom(DEPLOYMENTS).execute()
            dsl.deleteFrom(SERVERS).execute()
            dsl.deleteFrom(SERVER_TYPES).execute()
            dsl.deleteFrom(PROVIDERS).execute()
            dsl.deleteFrom(SERVICES).execute()
            dsl.deleteFrom(CONFIGURATION_VALUES).execute()
            dsl.deleteFrom(ENVIRONMENTS).execute()
            dsl.deleteFrom(RESOURCE_GROUPS).execute()
            dsl.deleteFrom(TENANTS).execute()
        }

        private fun randomName() = "d-" + UUID.randomUUID().toString().replace("-", "")

        data class Fixture(
            val service: ServiceId,
            val server: ServerId,
            val environment: EnvironmentId,
        )

        private fun fixture(
            withServiceConfig: Boolean = true,
            serverWithEnvironment: Boolean = true,
        ): Fixture {
            val tenant = tenantsRepository.create(randomName(), adminPermissions())
            val resourceGroup = resourceGroupsRepository.create(tenant.id, randomName(), adminPermissions())
            val service =
                servicesRepository.create(
                    resourceGroup.id,
                    randomName(),
                    "docker",
                    adminPermissions(),
                    if (withServiceConfig) mapOf("image" to "nginx") else null,
                )
            val provider = providersRepository.create(randomName(), "libvirt", adminPermissions())
            val serverType =
                serverTypesRepository.create(randomName(), provider.id, 1, 2, 16, DiskType.SSD, adminPermissions())
            val environment =
                environmentsRepository.create(
                    tenant = tenant.id,
                    name = randomName(),
                    sshPrivateKey = "private",
                    sshPublicKey = "public",
                    publicDefault = false,
                    permissions = adminPermissions(),
                )
            val server =
                serversRepository.create(
                    serverType.id,
                    "test-server",
                    tenant.id,
                    if (serverWithEnvironment) environment.id else null,
                    adminPermissions(),
                )
            return Fixture(service.id, server.id, environment.id)
        }

        @Test
        fun `create derives the environment from the target server`() {
            val fixture = fixture()

            val deployment = deploymentService.create(fixture.service, fixture.server, null, adminPermissions())

            deployment.environment.id shouldBe fixture.environment
            deployment.server.id shouldBe fixture.server
            deployment.version.shouldBeNull()
        }

        @Test
        fun `create pins a valid configuration version`() {
            val fixture = fixture()

            val deployment = deploymentService.create(fixture.service, fixture.server, 0, adminPermissions())

            deployment.version shouldBe 0
        }

        @Test
        fun `create rejects a server that is not attached to an environment`() {
            val fixture = fixture(serverWithEnvironment = false)

            shouldThrow<IllegalArgumentException> {
                deploymentService.create(fixture.service, fixture.server, null, adminPermissions())
            }
        }

        @Test
        fun `create rejects an unknown configuration version`() {
            val fixture = fixture()

            shouldThrow<IllegalArgumentException> {
                deploymentService.create(fixture.service, fixture.server, 99, adminPermissions())
            }
        }

        @Test
        fun `create rejects an unknown service`() {
            val fixture = fixture()

            shouldThrow<IllegalArgumentException> {
                deploymentService.create(ServiceId(UUID.randomUUID()), fixture.server, null, adminPermissions())
            }
        }
    }
