package de.solidblocks.cloud.model.extension

import de.solidblocks.base.entities.ServiceEnvironmentServerId
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.UserRepository
import de.solidblocks.cloud.model.ansible.AnsibleEventsRepository
import de.solidblocks.cloud.model.artifacts.ArtifactsRepository
import de.solidblocks.cloud.model.connect.ConnectDevicesRepository
import de.solidblocks.cloud.model.deployments.DeploymentsRepository
import de.solidblocks.cloud.model.domains.DomainsRepository
import de.solidblocks.cloud.model.environments.EnvironmentEntity
import de.solidblocks.cloud.model.environments.EnvironmentsRepository
import de.solidblocks.cloud.model.log.ActivityLogsRepository
import de.solidblocks.cloud.model.providers.ProviderEntity
import de.solidblocks.cloud.model.providers.ProvidersRepository
import de.solidblocks.cloud.model.randomName
import de.solidblocks.cloud.model.resourcegroups.ResourceGroupEntity
import de.solidblocks.cloud.model.resourcegroups.ResourceGroupsRepository
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.secrets.SecretsRepository
import de.solidblocks.cloud.model.servers.EnvironmentServerEntity
import de.solidblocks.cloud.model.servers.EnvironmentServersRepository
import de.solidblocks.cloud.model.servers.ServersRepository
import de.solidblocks.cloud.model.servertypes.DiskType
import de.solidblocks.cloud.model.servertypes.ServerTypeEntity
import de.solidblocks.cloud.model.servertypes.ServerTypesRepository
import de.solidblocks.cloud.model.serviceenvironments.ServiceEnvironmentEntity
import de.solidblocks.cloud.model.serviceenvironments.ServiceEnvironmentServersRepository
import de.solidblocks.cloud.model.serviceenvironments.ServiceEnvironmentsRepository
import de.solidblocks.cloud.model.services.ServiceArtifactsRepository
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.cloud.model.services.ServiceLinksRepository
import de.solidblocks.cloud.model.services.ServicesRepository
import de.solidblocks.cloud.model.status.EntityHealthRepository
import de.solidblocks.cloud.model.status.EntityStatusRepository
import de.solidblocks.cloud.model.takeouts.TakeoutsRepository
import de.solidblocks.cloud.model.tenants.TenantEntity
import de.solidblocks.cloud.model.tenants.TenantPurgeRepository
import de.solidblocks.cloud.model.tenants.TenantsRepository
import org.jooq.DSLContext
import org.springframework.context.ApplicationContext

class ModelTestbed(
    private val applicationContext: ApplicationContext,
) {
    val dsl = applicationContext.getBean(DSLContext::class.java)
    val servicesRepository = applicationContext.getBean(ServicesRepository::class.java)
    val environmentsRepository = applicationContext.getBean(EnvironmentsRepository::class.java)
    val resourceGroupsRepository = applicationContext.getBean(ResourceGroupsRepository::class.java)
    val tenantsRepository = applicationContext.getBean(TenantsRepository::class.java)
    val serversRepository = applicationContext.getBean(ServersRepository::class.java)
    val deploymentsRepository = applicationContext.getBean(DeploymentsRepository::class.java)
    val environmentServersRepository = applicationContext.getBean(EnvironmentServersRepository::class.java)
    val serverTypesRepository = applicationContext.getBean(ServerTypesRepository::class.java)
    val providersRepository = applicationContext.getBean(ProvidersRepository::class.java)
    val secretsRepository = applicationContext.getBean(SecretsRepository::class.java)
    val domainsRepository = applicationContext.getBean(DomainsRepository::class.java)
    val serviceEnvironmentsRepository = applicationContext.getBean(ServiceEnvironmentsRepository::class.java)
    val serviceEnvironmentServersRepository =
        applicationContext.getBean(ServiceEnvironmentServersRepository::class.java)
    val serviceLinksRepository = applicationContext.getBean(ServiceLinksRepository::class.java)
    val serviceArtifactsRepository = applicationContext.getBean(ServiceArtifactsRepository::class.java)
    val artifactsRepository = applicationContext.getBean(ArtifactsRepository::class.java)
    val takeoutsRepository = applicationContext.getBean(TakeoutsRepository::class.java)
    val userRepository = applicationContext.getBean(UserRepository::class.java)
    val connectDevicesRepository = applicationContext.getBean(ConnectDevicesRepository::class.java)
    val ansibleEventsRepository = applicationContext.getBean(AnsibleEventsRepository::class.java)
    val activityLogsRepository = applicationContext.getBean(ActivityLogsRepository::class.java)
    val entityHealthRepository = applicationContext.getBean(EntityHealthRepository::class.java)
    val entityStatusRepository = applicationContext.getBean(EntityStatusRepository::class.java)
    val tenantPurgeRepository = applicationContext.getBean(TenantPurgeRepository::class.java)

    /**
     * Empties every table of the schema, leaving the liquibase changelog, which a context booting
     * later in the same jvm reads to find the changelog applied.
     *
     * The tables come from the catalog and go in one `truncate`, like `mise run dev:data:restore`:
     * one statement over all tables cannot trip over the foreign keys between them, so there is no
     * deletion order to keep in step and no table a hand-kept list can miss.
     *
     * [BeforeSchemaCleanup] beans run first, so nothing this context started is still writing.
     * `truncate` waits for its locks rather than failing, and [CLEANUP_LOCK_TIMEOUT] bounds that
     * wait, so a writer that never stops surfaces as an error rather than a hung test run.
     */
    fun cleanAllTables() {
        applicationContext.getBeansOfType(BeforeSchemaCleanup::class.java).values.forEach {
            it.beforeSchemaCleanup()
        }

        dsl.transaction { tx ->
            tx.dsl().execute("set local lock_timeout = '$CLEANUP_LOCK_TIMEOUT'")

            val tables = tablesToWipe(tx.dsl())
            if (tables.isEmpty()) {
                return@transaction
            }

            tx.dsl().execute("truncate table ${tables.joinToString { "\"$it\"" }} cascade")
        }
    }

    /** Every base table of the current schema that holds rows of a test, newest schema and all. */
    private fun tablesToWipe(dsl: DSLContext): List<String> =
        dsl
            .fetch(
                """
                select table_name from information_schema.tables
                where table_schema = current_schema() and table_type = 'BASE TABLE'
                """.trimIndent(),
            ).map { it.get(0, String::class.java) }
            .filter { it !in LIQUIBASE_TABLES }

    fun tenantFixture(): TenantFixture {
        val tenant = tenantsRepository.create(randomName("tenant"), adminPermissions())
        val environment =
            environmentsRepository
                .create(
                    tenant = tenant.id,
                    name = ModelConstants.DEFAULT_ENVIRONMENT_NAME,
                    publicDefault = true,
                    permissions = adminPermissions(),
                ).created()

        return TenantFixture(tenantsRepository.get(tenant.id, adminPermissions())!!, environment)
    }

    /** [type] is what decides which resources the machines of this provider are made of. */
    fun providerFixture(
        type: String = "libvirt",
        description: String? = null,
    ): ProviderFixture = ProviderFixture(providersRepository.create(randomName("provider"), type, adminPermissions(), description))

    fun serverTypeFixture(provider: ProviderEntity = providerFixture().provider): ServerTypeFixture =
        ServerTypeFixture(
            provider,
            serverTypesRepository.create(
                randomName("server-type"),
                provider.id,
                cpus = 2,
                memory = 4096,
                diskSize = 40,
                diskType = DiskType.SSD,
                adminPermissions(),
            ),
        )

    fun resourceGroupFixture(): ResourceGroupFixture =
        tenantFixture().let {
            ResourceGroupFixture(
                it.tenant,
                it.environment,
                resourceGroupsRepository.create(it.tenant.id, randomName("resource-group"), adminPermissions()),
            )
        }

    /**
     * A service with a server and the pair that ties the two together. [pinServer] false leaves the
     * pair unpinned, the state of a service on shared infrastructure or one never deployed.
     * [providerType] is where the server comes from, which decides what a deployment provisions.
     */
    fun serviceFixture(
        pinServer: Boolean = true,
        providerType: String = "libvirt",
    ): ServiceFixture {
        val resourceGroup = resourceGroupFixture()
        val tenant = resourceGroup.tenant
        val environment = resourceGroup.environment
        val service =
            servicesRepository.create(
                resourceGroup.resourceGroup.id,
                randomName("service"),
                "docker",
                adminPermissions(),
            )
        val serverType = serverTypeFixture(providerFixture(providerType).provider)
        val server =
            environmentServersRepository.create(
                serverType.serverType.id,
                "test-server",
                environment.id,
                adminPermissions(),
            )

        // The pair the deployments of this fixture target, pinned to its server the way the first
        // deployment of a pair pins it. It is the scope the fixture's secrets are kept under.
        val serviceEnvironment =
            serviceEnvironmentsRepository.create(
                service.id,
                environment.id,
                adminPermissions(),
                server.id.takeIf { pinServer },
            )

        return ServiceFixture(
            tenant = tenant,
            resourceGroup = resourceGroup.resourceGroup,
            service = service,
            provider = serverType.provider,
            serverType = serverType.serverType,
            environment = environment,
            server = server,
            serviceEnvironment = serviceEnvironment,
            serviceEnvironmentServer = serviceEnvironmentServersRepository.getByServer(server.id)?.id,
        )
    }

    data class TenantFixture(
        val tenant: TenantEntity,
        val environment: EnvironmentEntity,
    )

    data class ProviderFixture(
        val provider: ProviderEntity,
    )

    data class ServerTypeFixture(
        val provider: ProviderEntity,
        val serverType: ServerTypeEntity,
    )

    data class EnvironmentFixture(
        val tenant: TenantEntity,
        val environment: EnvironmentEntity,
    )

    data class ResourceGroupFixture(
        val tenant: TenantEntity,
        val environment: EnvironmentEntity,
        val resourceGroup: ResourceGroupEntity,
    )

    data class ServiceFixture(
        val tenant: TenantEntity,
        val resourceGroup: ResourceGroupEntity,
        val service: ServiceEntity,
        val provider: ProviderEntity,
        val serverType: ServerTypeEntity,
        val environment: EnvironmentEntity,
        val server: EnvironmentServerEntity,
        /** The service/environment pair, and so the scope the fixture's per-pair secrets belong to. */
        val serviceEnvironment: ServiceEnvironmentEntity,
        /**
         * The placement slot the fixture's machine fills, and so the scope its wireguard identity
         * belongs to. Null when the fixture left the pair unplaced.
         */
        val serviceEnvironmentServer: ServiceEnvironmentServerId?,
    )

    companion object {
        /**
         * The liquibase bookkeeping the wipe leaves alone: it describes the schema, and a context
         * booting later in the same jvm reads it to find the changelog applied.
         */
        private val LIQUIBASE_TABLES = setOf("databasechangelog", "databasechangeloglock")

        /** How long the wipe waits for a writer to let go before it gives up and says so. */
        private const val CLEANUP_LOCK_TIMEOUT = "30s"
    }
}
