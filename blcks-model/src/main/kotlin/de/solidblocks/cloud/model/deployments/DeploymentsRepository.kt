package de.solidblocks.cloud.model.deployments

import de.solidblocks.base.entities.ArtifactId
import de.solidblocks.base.entities.DeploymentId
import de.solidblocks.base.entities.DeploymentName
import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.EnvironmentName
import de.solidblocks.base.entities.EnvironmentResourceId
import de.solidblocks.base.entities.ResourceEntityReference
import de.solidblocks.base.entities.ResourceGroupId
import de.solidblocks.base.entities.ResourceGroupName
import de.solidblocks.base.entities.ResourceGroupResourceId
import de.solidblocks.base.entities.ServerId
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
import de.solidblocks.cloud.model.environments.EnvironmentEntityReference
import de.solidblocks.cloud.model.resourcegroups.ResourceGroupEntityReference
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.services.ServiceEntityReference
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
        artifact: ArtifactId? = null,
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
        dsl
            .update(DEPLOYMENTS)
            .set(DEPLOYMENTS.SUPERSEDED_BY, id.uuid)
            .where(
                DEPLOYMENTS.SERVICE
                    .eq(service.uuid)
                    .and(DEPLOYMENTS.ENVIRONMENT.eq(environment.uuid))
                    .and(DEPLOYMENTS.SUPERSEDED_BY.isNull),
            ).execute()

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
                DEPLOYMENTS.ARTIFACT,
            ).values(
                id.uuid,
                newResourceId(),
                service.uuid,
                environment.uuid,
                version,
                modelNow(),
                null,
                artifact?.uuid,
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
                .on(SERVERS.DEPLOYMENT.eq(DEPLOYMENTS.ID))
                .leftJoin(superseded)
                .on(DEPLOYMENTS.SUPERSEDED_BY.eq(superseded.ID))
                .leftJoin(healthRepository.latestHealth)
                .on(DEPLOYMENTS.ID.eq(healthRepository.latestHealthEntity()))
                .leftJoin(statusRepository.latestStatus)
                .on(DEPLOYMENTS.ID.eq(statusRepository.latestStatusEntity()))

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

        // The servers left join multiplies rows per assigned server, so a plain SQL limit would
        // cut server rows, not deployments; a distinct subselect picks the first [limit]
        // deployment ids instead and the outer query is restricted to them.
        val limitedWhere =
            limit?.let {
                val limited =
                    dsl
                        .selectDistinct(DEPLOYMENTS.ID, DEPLOYMENTS.CREATED)
                        .from(joins)
                        .where(where)
                        .orderBy(DEPLOYMENTS.CREATED.asc())
                        .limit(it)
                        .asTable("limited")
                where.and(DEPLOYMENTS.ID.`in`(dsl.select(limited.field(DEPLOYMENTS.ID)).from(limited)))
            } ?: where

        return dsl
            .selectFrom(joins)
            .where(limitedWhere)
            .orderBy(DEPLOYMENTS.CREATED.asc(), SERVERS.CREATED.asc())
            // The servers left join multiplies rows per assigned server, so deployments are
            // grouped after fetching.
            .fetchGroups(DEPLOYMENTS.ID)
            .values
            .map { records ->
                val it = records.first()
                DeploymentEntity(
                    id = DeploymentId(it.get(DEPLOYMENTS.ID)!!),
                    name = DeploymentName(it.get(DEPLOYMENTS.RESOURCE_ID)!!),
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
                    servers =
                        records.mapNotNull { record ->
                            record.get(SERVERS.ID)?.let { serverId ->
                                ResourceEntityReference(
                                    ServerId(serverId),
                                    ServerResourceId(record.get(SERVERS.RESOURCE_ID)!!),
                                )
                            }
                        },
                    version = it.get(DEPLOYMENTS.VERSION)!!,
                    artifact = it.get(DEPLOYMENTS.ARTIFACT)?.let { artifact -> ArtifactId(artifact) },
                    created = it.get(DEPLOYMENTS.CREATED)!!.toInstant(),
                    supersededBy =
                        it.get(superseded.ID)?.let { _ ->
                            ResourceEntityReference(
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
                    .leftJoin(statusRepository.latestStatus)
                    .on(DEPLOYMENTS.ID.eq(statusRepository.latestStatusEntity())),
            ).where(
                DEPLOYMENTS.SERVICE
                    .eq(service.uuid)
                    .and(DEPLOYMENTS.ENVIRONMENT.eq(environment.uuid))
                    .and(
                        statusRepository.latestStatus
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
