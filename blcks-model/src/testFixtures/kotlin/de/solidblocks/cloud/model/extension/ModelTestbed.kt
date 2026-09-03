package de.solidblocks.cloud.model.extension

import de.solidblocks.base.entities.ServiceEnvironmentServerId
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.UserRepository
import de.solidblocks.cloud.model.ansible.AnsibleEventsRepository
import de.solidblocks.cloud.model.artifacts.ArtifactsRepository
import de.solidblocks.cloud.model.connect.ConnectDevicesRepository
import de.solidblocks.cloud.model.db.tables.references.ACTIVITY_LOG
import de.solidblocks.cloud.model.db.tables.references.ANSIBLE_EVENTS
import de.solidblocks.cloud.model.db.tables.references.ARTIFACTS
import de.solidblocks.cloud.model.db.tables.references.CONNECT_DEVICES
import de.solidblocks.cloud.model.db.tables.references.DEPLOYMENTS
import de.solidblocks.cloud.model.db.tables.references.DEPLOYMENT_INSTANCES
import de.solidblocks.cloud.model.db.tables.references.DEPLOYMENT_SECRETS
import de.solidblocks.cloud.model.db.tables.references.DOMAINS
import de.solidblocks.cloud.model.db.tables.references.ENTITY_HEALTH
import de.solidblocks.cloud.model.db.tables.references.ENTITY_STATUS
import de.solidblocks.cloud.model.db.tables.references.ENVIRONMENTS
import de.solidblocks.cloud.model.db.tables.references.PROVIDERS
import de.solidblocks.cloud.model.db.tables.references.RESOURCE_GROUPS
import de.solidblocks.cloud.model.db.tables.references.SECRETS
import de.solidblocks.cloud.model.db.tables.references.SERVERS
import de.solidblocks.cloud.model.db.tables.references.SERVER_TYPES
import de.solidblocks.cloud.model.db.tables.references.SERVICES
import de.solidblocks.cloud.model.db.tables.references.SERVICE_ARTIFACTS
import de.solidblocks.cloud.model.db.tables.references.SERVICE_CONFIGURATIONS
import de.solidblocks.cloud.model.db.tables.references.SERVICE_DOMAINS
import de.solidblocks.cloud.model.db.tables.references.SERVICE_ENVIRONMENTS
import de.solidblocks.cloud.model.db.tables.references.SERVICE_ENVIRONMENT_SERVERS
import de.solidblocks.cloud.model.db.tables.references.SERVICE_LINKS
import de.solidblocks.cloud.model.db.tables.references.SHEDLOCK
import de.solidblocks.cloud.model.db.tables.references.TAKEOUTS
import de.solidblocks.cloud.model.db.tables.references.TENANTS
import de.solidblocks.cloud.model.db.tables.references.USERS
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
import org.jooq.Table
import org.springframework.context.ApplicationContext

class ModelTestbed(
    applicationContext: ApplicationContext,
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
     * One transaction with the deferrable checks pushed to its end: services and
     * service_configurations reference each other (fk_services_current_configuration is
     * deferred), so no per-table order satisfies both with statement-level commits. The
     * order still has to satisfy the immediate foreign keys, which deferring leaves alone.
     */
    fun cleanAllTables() {
        dsl.transaction { tx ->
            tx.dsl().execute("SET CONSTRAINTS ALL DEFERRED")
            TABLES_IN_DELETION_ORDER.forEach { tx.dsl().deleteFrom(it).execute() }
        }
    }

    fun tenantFixture(): TenantFixture {
        val tenant = tenantsRepository.create(randomName("tenant"), adminPermissions())
        val environment =
            environmentsRepository.create(
                tenant = tenant.id,
                name = ModelConstants.DEFAULT_ENVIRONMENT_NAME,
                publicDefault = true,
                permissions = adminPermissions(),
            )

        return TenantFixture(tenantsRepository.get(tenant.id, adminPermissions())!!, environment)
    }

    fun providerFixture(): ProviderFixture =
        ProviderFixture(providersRepository.create(randomName("provider"), "libvirt", adminPermissions()))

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
     * A service with a machine and the pair that ties the two together. [pinServer] leaves the pair
     * unpinned when false, which is the state of a service that runs on shared infrastructure or
     * has never been rolled out - a deployment of it lands on no machine.
     */
    fun serviceFixture(pinServer: Boolean = true): ServiceFixture {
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
        val serverType = serverTypeFixture()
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
        // Children before parents so a delete is never blocked by a foreign key. Every table of
        // the schema, which TenantPurgeRepositoryTest holds it to.
        val TABLES_IN_DELETION_ORDER: List<Table<*>> =
            listOf(
                ANSIBLE_EVENTS,
                SECRETS,
                ACTIVITY_LOG,
                TAKEOUTS,
                // an instance references its deployment and its server, so it goes before both
                DEPLOYMENT_INSTANCES,
                // the generations a deployment pinned; they reference only their deployment
                DEPLOYMENT_SECRETS,
                DEPLOYMENTS,
                // the slots reference servers and are referenced by the secrets above, so they go
                // after those and before both of their parents
                SERVICE_ENVIRONMENT_SERVERS,
                SERVICE_ENVIRONMENTS,
                SERVERS,
                SERVICE_DOMAINS,
                SERVICE_LINKS,
                SERVICE_ARTIFACTS,
                ARTIFACTS,
                SERVICE_CONFIGURATIONS,
                SERVICES,
                SERVER_TYPES,
                ENVIRONMENTS,
                RESOURCE_GROUPS,
                USERS,
                ENTITY_STATUS,
                ENTITY_HEALTH,
                PROVIDERS,
                DOMAINS,
                CONNECT_DEVICES,
                TENANTS,
                SHEDLOCK,
            )
    }
}
