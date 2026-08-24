package de.solidblocks.cloud.model.deployments

import de.solidblocks.base.entities.DeploymentId
import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.EnvironmentName
import de.solidblocks.base.entities.EnvironmentResourceId
import de.solidblocks.base.entities.ResourceGroupId
import de.solidblocks.base.entities.ResourceGroupName
import de.solidblocks.base.entities.ResourceGroupResourceId
import de.solidblocks.base.entities.ServerId
import de.solidblocks.base.entities.ServerName
import de.solidblocks.base.entities.ServerResourceId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.ServiceName
import de.solidblocks.base.entities.ServiceResourceId
import de.solidblocks.base.entities.TenantId
import de.solidblocks.cloud.model.BaseRepository
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.ModelConstants.newResourceId
import de.solidblocks.cloud.model.db.tables.references.DEPLOYMENTS
import de.solidblocks.cloud.model.db.tables.references.ENTITY_STATUS
import de.solidblocks.cloud.model.db.tables.references.ENVIRONMENTS
import de.solidblocks.cloud.model.db.tables.references.RESOURCE_GROUPS
import de.solidblocks.cloud.model.db.tables.references.SERVERS
import de.solidblocks.cloud.model.db.tables.references.SERVICES
import de.solidblocks.cloud.model.db.tables.references.TENANTS
import de.solidblocks.cloud.model.references.DeploymentEntityReference
import de.solidblocks.cloud.model.references.EnvironmentEntityReference
import de.solidblocks.cloud.model.references.ResourceGroupEntityReference
import de.solidblocks.cloud.model.references.ServerEntityReference
import de.solidblocks.cloud.model.references.ServiceEntityReference
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.status.EntityHealthRepository
import de.solidblocks.cloud.model.status.EntityStatusRepository
import de.solidblocks.cloud.model.tenants.toTenantEntityReference
import org.jooq.Condition
import org.jooq.DSLContext
import org.jooq.impl.DSL
import org.jooq.impl.DSL.count
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional

@Repository
class DeploymentsRepository(
    dsl: DSLContext,
    val healthRepository: EntityHealthRepository,
    val statusRepository: EntityStatusRepository,
) : BaseRepository<DeploymentEntity, DeploymentId>(dsl) {
    @Transactional
    fun create(
        service: ServiceId,
        environment: EnvironmentId,
        permissions: ResourcePermissions,
        version: Int,
        server: ServerId? = null,
    ): DeploymentEntity {
        // Mirrors the soft-delete guard in ServicesRepository.markDeleted: deployments may only
        // target current services.
        check(
            dsl.fetchExists(SERVICES, SERVICES.ID.eq(service.uuid).and(SERVICES.DELETED.isNull)),
        ) {
            "deployments may only target existing non-deleted services"
        }

        val id = DeploymentId(newId())

        // Supersede the currently active deployment before inserting the new one, so
        // idx_deployments_service_environment_active never sees two active rows; the
        // deferred superseded_by FK is only checked at commit, when the new row exists.
        // The superseded row's server carries over: a service stays on its server in an
        // environment, so a redeployment inherits it and must never bring its own.
        val supersededServer =
            dsl
                .update(DEPLOYMENTS)
                .set(DEPLOYMENTS.SUPERSEDED_BY, id.uuid)
                .where(
                    DEPLOYMENTS.SERVICE
                        .eq(service.uuid)
                        .and(DEPLOYMENTS.ENVIRONMENT.eq(environment.uuid))
                        .and(DEPLOYMENTS.SUPERSEDED_BY.isNull),
                ).returning(DEPLOYMENTS.SERVER)
                .fetchOne()

        check(supersededServer == null || server == null) {
            "a redeployment inherits its server and must not pass one"
        }

        dsl
            .insertInto(DEPLOYMENTS)
            .columns(
                DEPLOYMENTS.ID,
                DEPLOYMENTS.RESOURCE_ID,
                DEPLOYMENTS.SERVICE,
                DEPLOYMENTS.ENVIRONMENT,
                DEPLOYMENTS.VERSION,
                DEPLOYMENTS.CREATED,
                DEPLOYMENTS.SUPERSEDED_BY,
                DEPLOYMENTS.SERVER,
            ).values(
                id.uuid,
                newResourceId(),
                service.uuid,
                environment.uuid,
                version,
                modelNow(),
                null,
                server?.uuid ?: supersededServer?.get(DEPLOYMENTS.SERVER),
            ).execute()

        return checkNotNull(get(id, permissions)) {
            "created deployment ${id.uuid} is not visible with the given permissions"
        }
    }

    override fun list(
        permissions: ResourcePermissions,
        filter: Condition?,
        limit: Int?,
    ): List<DeploymentEntity> {
        val superseded = DEPLOYMENTS.`as`("superseded")
        // The primary TENANTS join resolves the environment's tenant; the service's resource
        // group may (in principle) belong to a different tenant, so it gets its own alias.
        // A deployment is only visible to permissions covering both of them - nothing builds
        // one that straddles two tenants, and if anything ever did, neither tenant would get
        // to read the other's half of it through this.
        val resourceGroupTenants = TENANTS.`as`("resource_group_tenants")

        val joins =
            DEPLOYMENTS
                .join(SERVICES)
                .on(DEPLOYMENTS.SERVICE.eq(SERVICES.ID))
                .join(RESOURCE_GROUPS)
                .on(SERVICES.RESOURCE_GROUP.eq(RESOURCE_GROUPS.ID))
                .join(resourceGroupTenants)
                .on(RESOURCE_GROUPS.TENANT.eq(resourceGroupTenants.ID))
                .join(ENVIRONMENTS)
                .on(DEPLOYMENTS.ENVIRONMENT.eq(ENVIRONMENTS.ID))
                .join(TENANTS)
                .on(ENVIRONMENTS.TENANT.eq(TENANTS.ID))
                .leftJoin(SERVERS)
                .on(DEPLOYMENTS.SERVER.eq(SERVERS.ID))
                .leftJoin(superseded)
                .on(DEPLOYMENTS.SUPERSEDED_BY.eq(superseded.ID))
                .leftJoin(healthRepository.latestPerEntity)
                .on(DEPLOYMENTS.ID.eq(healthRepository.latestPerEntityKey()))
                .leftJoin(statusRepository.latestPerEntity)
                .on(DEPLOYMENTS.ID.eq(statusRepository.latestPerEntityKey()))

        val where =
            DSL
                .noCondition()
                .and(filter)
                .and(
                    createPermissionConditions(
                        permissions.permissions,
                        tenants = TENANTS,
                        resourceGroups = RESOURCE_GROUPS,
                        environments = ENVIRONMENTS,
                        additionalTenants = listOf(resourceGroupTenants),
                    ),
                )

        return dsl
            .selectFrom(joins)
            .where(where)
            .orderBy(DEPLOYMENTS.CREATED.asc())
            .apply { limit?.let { this.limit(it) } }
            .fetch()
            .map {
                DeploymentEntity(
                    id = DeploymentId(it.get(DEPLOYMENTS.ID)!!),
                    health = healthRepository.toHealthOrDefault(it, it.get(DEPLOYMENTS.ID)!!),
                    status = statusRepository.toStatusOrDefault(it, it.get(DEPLOYMENTS.ID)!!, DeploymentStatus.unknown),
                    resourceId = DeploymentResourceId(it.get(DEPLOYMENTS.RESOURCE_ID)!!),
                    service =
                        ServiceEntityReference(
                            ServiceId(it.get(SERVICES.ID)!!),
                            ServiceResourceId(it.get(SERVICES.RESOURCE_ID)!!),
                            ServiceName(it.get(SERVICES.NAME)!!),
                            it.get(SERVICES.TYPE)!!,
                            ResourceGroupEntityReference(
                                ResourceGroupId(it.get(RESOURCE_GROUPS.ID)!!),
                                ResourceGroupResourceId(it.get(RESOURCE_GROUPS.RESOURCE_ID)!!),
                                ResourceGroupName(it.get(RESOURCE_GROUPS.NAME)!!),
                                it.toTenantEntityReference(resourceGroupTenants),
                            ),
                        ),
                    server =
                        it.get(SERVERS.ID)?.let { serverId ->
                            ServerEntityReference(
                                ServerId(serverId),
                                ServerResourceId(it.get(SERVERS.RESOURCE_ID)!!),
                                ServerName(it.get(SERVERS.NAME)!!),
                            )
                        },
                    version = it.get(DEPLOYMENTS.VERSION)!!,
                    created = it.get(DEPLOYMENTS.CREATED)!!.toInstant(),
                    supersededBy =
                        it.get(superseded.ID)?.let { _ ->
                            DeploymentEntityReference(
                                DeploymentId(it.get(superseded.ID)!!),
                                DeploymentResourceId(it.get(superseded.RESOURCE_ID)!!),
                            )
                        },
                    environment =
                        EnvironmentEntityReference(
                            EnvironmentId(it.get(ENVIRONMENTS.ID)!!),
                            EnvironmentResourceId(it.get(ENVIRONMENTS.RESOURCE_ID)!!),
                            EnvironmentName(it.get(ENVIRONMENTS.NAME)!!),
                            it.toTenantEntityReference(),
                        ),
                )
            }
    }

    override fun get(
        id: DeploymentId,
        permissions: ResourcePermissions,
    ): DeploymentEntity? = list(permissions, DEPLOYMENTS.ID.eq(id.uuid), null).singleOrNull()

    fun get(
        id: DeploymentResourceId,
        permissions: ResourcePermissions,
    ): DeploymentEntity? = list(permissions, DEPLOYMENTS.RESOURCE_ID.eq(id.id), null).singleOrNull()

    fun list(
        service: ServiceId,
        permissions: ResourcePermissions,
    ) = list(permissions, DEPLOYMENTS.SERVICE.eq(service.uuid))

    fun runningDeployments(
        service: ServiceId,
        environment: EnvironmentId,
        permissions: ResourcePermissions,
    ): Int {
        // both tenants of a deployment, as in [list]
        val resourceGroupTenants = TENANTS.`as`("resource_group_tenants")

        return dsl
            .select(count())
            .from(
                DEPLOYMENTS
                    .join(SERVICES)
                    .on(DEPLOYMENTS.SERVICE.eq(SERVICES.ID))
                    .join(RESOURCE_GROUPS)
                    .on(SERVICES.RESOURCE_GROUP.eq(RESOURCE_GROUPS.ID))
                    .join(resourceGroupTenants)
                    .on(RESOURCE_GROUPS.TENANT.eq(resourceGroupTenants.ID))
                    .join(ENVIRONMENTS)
                    .on(DEPLOYMENTS.ENVIRONMENT.eq(ENVIRONMENTS.ID))
                    .join(TENANTS)
                    .on(ENVIRONMENTS.TENANT.eq(TENANTS.ID))
                    .leftJoin(statusRepository.latestPerEntity)
                    .on(DEPLOYMENTS.ID.eq(statusRepository.latestPerEntityKey())),
            ).where(
                DEPLOYMENTS.SERVICE
                    .eq(service.uuid)
                    .and(DEPLOYMENTS.ENVIRONMENT.eq(environment.uuid))
                    .and(
                        statusRepository.latestPerEntity
                            .field(ENTITY_STATUS.STATUS)!!
                            .`in`(DeploymentStatus.IN_PROGRESS.map { it.name }),
                    ).and(
                        createPermissionConditions(
                            permissions.permissions,
                            tenants = TENANTS,
                            resourceGroups = RESOURCE_GROUPS,
                            environments = ENVIRONMENTS,
                            additionalTenants = listOf(resourceGroupTenants),
                        ),
                    ),
            ).fetchSingle()
            .component1()
    }

    fun list(
        environment: EnvironmentId,
        permissions: ResourcePermissions,
    ) = list(permissions, DEPLOYMENTS.ENVIRONMENT.eq(environment.uuid))

    fun list(
        tenant: TenantId,
        permissions: ResourcePermissions,
    ) = list(permissions, ENVIRONMENTS.TENANT.eq(tenant.uuid))

    fun listActive(
        environment: EnvironmentId?,
        service: ServiceId?,
        permissions: ResourcePermissions,
    ) = list(
        permissions,
        DEPLOYMENTS.SUPERSEDED_BY
            .isNull
            .and(
                if (service == null) DSL.noCondition() else DEPLOYMENTS.SERVICE.eq(service.uuid),
            ).and(
                if (environment == null) DSL.noCondition() else DEPLOYMENTS.ENVIRONMENT.eq(environment.uuid),
            ),
    )

    fun activeDeployment(
        environment: EnvironmentId,
        service: ServiceId,
        permissions: ResourcePermissions,
    ) = listActive(environment, service, permissions).singleOrNull()

    fun activeDeployments(
        environment: EnvironmentId,
        permissions: ResourcePermissions,
    ) = listActive(environment, null, permissions)

    fun activeDeployments(
        service: ServiceId,
        permissions: ResourcePermissions,
    ) = listActive(null, service, permissions)

    fun activeDeployments(
        tenant: TenantId,
        permissions: ResourcePermissions,
    ) = list(
        permissions,
        DEPLOYMENTS.SUPERSEDED_BY
            .isNull()
            .and(TENANTS.ID.eq(tenant.uuid)),
    )

    fun activeDeployments(
        server: ServerId,
        permissions: ResourcePermissions,
    ) = list(
        permissions,
        DEPLOYMENTS.SUPERSEDED_BY
            .isNull()
            .and(DEPLOYMENTS.SERVER.eq(server.uuid)),
    )

    fun activeDeployments(permissions: ResourcePermissions) = listActive(null, null, permissions)

    fun hasActiveDeployment(
        environment: EnvironmentId,
        service: ServiceId,
        permissions: ResourcePermissions,
    ) = activeDeployment(environment, service, permissions) != null

    fun isActive(
        deployment: DeploymentId,
        permissions: ResourcePermissions,
    ) = list(
        permissions,
        DEPLOYMENTS.SUPERSEDED_BY
            .isNull()
            .and(DEPLOYMENTS.ID.eq(deployment.uuid)),
    ).isNotEmpty()

    fun previousDeployment(
        id: DeploymentId,
        permissions: ResourcePermissions,
    ): DeploymentEntity? = list(permissions, DEPLOYMENTS.SUPERSEDED_BY.eq(id.uuid)).singleOrNull()
}
