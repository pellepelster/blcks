package de.solidblocks.cloud.model.deployments

import de.solidblocks.base.entities.DeploymentId
import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.ResourceGroupId
import de.solidblocks.base.entities.ResourceGroupName
import de.solidblocks.base.entities.ResourceGroupResourceId
import de.solidblocks.base.entities.ServerId
import de.solidblocks.base.entities.ServiceEnvironmentId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.ServiceName
import de.solidblocks.base.entities.ServiceResourceId
import de.solidblocks.base.entities.TenantId
import de.solidblocks.cloud.model.BaseRepository
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.ModelConstants.newResourceId
import de.solidblocks.cloud.model.Page
import de.solidblocks.cloud.model.db.tables.references.DEPLOYMENTS
import de.solidblocks.cloud.model.db.tables.references.DEPLOYMENT_INSTANCES
import de.solidblocks.cloud.model.db.tables.references.ENTITY_STATUS
import de.solidblocks.cloud.model.db.tables.references.ENVIRONMENTS
import de.solidblocks.cloud.model.db.tables.references.RESOURCE_GROUPS
import de.solidblocks.cloud.model.db.tables.references.SERVERS
import de.solidblocks.cloud.model.db.tables.references.SERVICES
import de.solidblocks.cloud.model.db.tables.references.SERVICE_ENVIRONMENTS
import de.solidblocks.cloud.model.db.tables.references.SERVICE_LINKS
import de.solidblocks.cloud.model.db.tables.references.TAKEOUTS
import de.solidblocks.cloud.model.db.tables.references.TENANTS
import de.solidblocks.cloud.model.environments.toEnvironmentEntityReference
import de.solidblocks.cloud.model.references.DeploymentEntityReference
import de.solidblocks.cloud.model.references.ResourceGroupEntityReference
import de.solidblocks.cloud.model.references.ServiceEntityReference
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.servers.ServerDeletionResult
import de.solidblocks.cloud.model.servers.ServersRepository
import de.solidblocks.cloud.model.serviceenvironments.ServiceEnvironmentServersRepository
import de.solidblocks.cloud.model.services.ServicesRepository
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
    private val services: ServicesRepository,
    private val placement: ServiceEnvironmentServersRepository,
    private val instances: DeploymentInstancesRepository,
    private val servers: ServersRepository,
) : BaseRepository<DeploymentEntity, DeploymentId>(dsl) {
    private val superseded = DEPLOYMENTS.`as`("superseded")

    @Transactional
    fun create(
        service: ServiceId,
        environment: EnvironmentId,
        permissions: ResourcePermissions,
        version: Int,
    ): DeploymentEntity {
        val tenant =
            checkNotNull(
                dsl
                    .select(ENVIRONMENTS.TENANT)
                    .from(ENVIRONMENTS)
                    .where(ENVIRONMENTS.ID.eq(environment.uuid))
                    .fetchOne(ENVIRONMENTS.TENANT),
            ) { "environment ${environment.uuid} does not exist" }

        check(services.lockCurrent(service, SERVICES.TENANT.eq(tenant))) {
            "deployments may only target existing non-deleted services of the environment's tenant"
        }

        val pair =
            checkNotNull(
                dsl
                    .selectFrom(SERVICE_ENVIRONMENTS)
                    .where(
                        SERVICE_ENVIRONMENTS.SERVICE
                            .eq(service.uuid)
                            .and(SERVICE_ENVIRONMENTS.ENVIRONMENT.eq(environment.uuid)),
                    ).fetchOne(),
            ) { "service ${service.uuid} has no service environment in ${environment.uuid}; the first deployment makes the pair first" }
        val slots = placement.list(ServiceEnvironmentId(pair.id!!))

        val active =
            dsl
                .selectFrom(DEPLOYMENTS)
                .where(
                    DEPLOYMENTS.SERVICE
                        .eq(service.uuid)
                        .and(DEPLOYMENTS.ENVIRONMENT.eq(environment.uuid))
                        .and(ACTIVE),
                ).forUpdate()
                .fetchOne()
        check(active?.deletionRequested == null) {
            "deployment ${active?.id} is being undeployed and cannot be superseded"
        }

        val going =
            if (slots.isEmpty()) {
                emptyList()
            } else {
                dsl
                    .selectFrom(SERVERS)
                    .where(SERVERS.ID.`in`(slots.map { it.server.id.uuid }))
                    .forShare()
                    .fetch()
                    .filter { it.deletionRequested != null && it.deleted == null }
            }

        check(going.isEmpty()) {
            "server ${going.first().id} of service ${service.uuid} in environment ${environment.uuid} is being destroyed"
        }

        val id = DeploymentId(newId())

        dsl
            .update(DEPLOYMENTS)
            .set(DEPLOYMENTS.SUPERSEDED_BY, id.uuid)
            .where(
                DEPLOYMENTS.SERVICE
                    .eq(service.uuid)
                    .and(DEPLOYMENTS.ENVIRONMENT.eq(environment.uuid))
                    .and(ACTIVE),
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
                DEPLOYMENTS.TENANT,
            ).values(
                id.uuid,
                newResourceId(),
                service.uuid,
                environment.uuid,
                version,
                modelNow(),
                null,
                tenant,
            ).execute()

        slots.filterNot { it.vacant }.forEach { instances.create(id, it.server.id, it.role, it.index) }

        return checkNotNull(get(id, permissions)) {
            "created deployment ${id.uuid} is not visible with the given permissions"
        }
    }

    private fun joins() =
        DEPLOYMENTS
            .join(SERVICES)
            .on(DEPLOYMENTS.SERVICE.eq(SERVICES.ID))
            .join(RESOURCE_GROUPS)
            .on(SERVICES.RESOURCE_GROUP.eq(RESOURCE_GROUPS.ID))
            .join(ENVIRONMENTS)
            .on(DEPLOYMENTS.ENVIRONMENT.eq(ENVIRONMENTS.ID))
            .join(TENANTS)
            .on(DEPLOYMENTS.TENANT.eq(TENANTS.ID))
            .leftJoin(superseded)
            .on(DEPLOYMENTS.SUPERSEDED_BY.eq(superseded.ID))
            .leftJoin(healthRepository.latestPerEntity(DEPLOYMENTS.ID))
            .on(DSL.trueCondition())
            .leftJoin(statusRepository.latestPerEntity(DEPLOYMENTS.ID))
            .on(DSL.trueCondition())

    private fun where(
        permissions: ResourcePermissions,
        filter: Condition?,
    ) = DSL
        .noCondition()
        .and(filter)
        .and(
            createPermissionConditions(
                permissions.permissions,
                tenants = TENANTS,
                resourceGroups = RESOURCE_GROUPS,
                environments = ENVIRONMENTS,
            ),
        )

    override fun list(
        permissions: ResourcePermissions,
        filter: Condition?,
        limit: Int?,
    ): List<DeploymentEntity> {
        val rows =
            dsl
                .selectFrom(joins())
                .where(where(permissions, filter))
                .orderBy(DEPLOYMENTS.CREATED.asc())
                .apply { limit?.let { this.limit(it) } }
                .fetch()

        return rows.toDeploymentEntities()
    }

    fun page(
        permissions: ResourcePermissions,
        filter: Condition?,
        page: Int,
        pageSize: Int,
    ): Page<DeploymentEntity> {
        val where = where(permissions, filter)

        return pageOf(
            page,
            pageSize,
            count = { dsl.fetchCount(joins(), where) },
            window = { limit, offset ->
                dsl
                    .selectFrom(joins())
                    .where(where)
                    .orderBy(DEPLOYMENTS.CREATED.desc(), DEPLOYMENTS.ID.desc())
                    .limit(limit)
                    .offset(offset)
                    .fetch()
                    .toDeploymentEntities()
            },
        )
    }

    private fun org.jooq.Result<out org.jooq.Record>.toDeploymentEntities(): List<DeploymentEntity> {
        val rows = this

        val instancesByDeployment =
            instances
                .list(rows.map { DeploymentId(it.get(DEPLOYMENTS.ID)!!) })
                .groupBy { it.deployment.id.uuid }

        return rows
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
                            it.get(SERVICES.VERSION)!!,
                            ResourceGroupEntityReference(
                                ResourceGroupId(it.get(RESOURCE_GROUPS.ID)!!),
                                ResourceGroupResourceId(it.get(RESOURCE_GROUPS.RESOURCE_ID)!!),
                                ResourceGroupName(it.get(RESOURCE_GROUPS.NAME)!!),
                                it.toTenantEntityReference(),
                            ),
                        ),
                    instances = instancesByDeployment[it.get(DEPLOYMENTS.ID)!!].orEmpty(),
                    version = it.get(DEPLOYMENTS.VERSION)!!,
                    created = it.get(DEPLOYMENTS.CREATED)!!.toInstant(),
                    deletionRequested = it.get(DEPLOYMENTS.DELETION_REQUESTED)?.toInstant(),
                    deleted = it.get(DEPLOYMENTS.DELETED)?.toInstant(),
                    supersededBy =
                        it.get(superseded.ID)?.let { _ ->
                            DeploymentEntityReference(
                                DeploymentId(it.get(superseded.ID)!!),
                                DeploymentResourceId(it.get(superseded.RESOURCE_ID)!!),
                            )
                        },
                    environment = it.toEnvironmentEntityReference(),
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
    ): Int =
        dsl
            .select(count())
            .from(
                DEPLOYMENTS
                    .join(SERVICES)
                    .on(DEPLOYMENTS.SERVICE.eq(SERVICES.ID))
                    .join(RESOURCE_GROUPS)
                    .on(SERVICES.RESOURCE_GROUP.eq(RESOURCE_GROUPS.ID))
                    .join(ENVIRONMENTS)
                    .on(DEPLOYMENTS.ENVIRONMENT.eq(ENVIRONMENTS.ID))
                    .join(TENANTS)
                    .on(DEPLOYMENTS.TENANT.eq(TENANTS.ID))
                    .leftJoin(statusRepository.latestPerEntity(DEPLOYMENTS.ID))
                    .on(DSL.trueCondition()),
            ).where(
                DEPLOYMENTS.SERVICE
                    .eq(service.uuid)
                    .and(DEPLOYMENTS.ENVIRONMENT.eq(environment.uuid))
                    .and(
                        statusRepository.latestFields
                            .field(ENTITY_STATUS.STATUS)!!
                            .`in`(DeploymentStatus.IN_PROGRESS.map { it.name }),
                    ).and(
                        createPermissionConditions(
                            permissions.permissions,
                            tenants = TENANTS,
                            resourceGroups = RESOURCE_GROUPS,
                            environments = ENVIRONMENTS,
                        ),
                    ),
            ).fetchSingle()
            .component1()

    fun list(
        environment: EnvironmentId,
        permissions: ResourcePermissions,
    ) = list(permissions, DEPLOYMENTS.ENVIRONMENT.eq(environment.uuid))

    fun list(
        tenant: TenantId,
        permissions: ResourcePermissions,
    ) = list(permissions, DEPLOYMENTS.TENANT.eq(tenant.uuid))

    fun activeDeploymentsByEnvironmentName(
        service: ServiceId,
        permissions: ResourcePermissions,
    ): List<DeploymentEntity> {
        val where = where(permissions, ACTIVE.and(DEPLOYMENTS.SERVICE.eq(service.uuid)))

        return dsl
            .selectFrom(joins())
            .where(where)
            .orderBy(ENVIRONMENTS.NAME.asc(), DEPLOYMENTS.ID.asc())
            .fetch()
            .toDeploymentEntities()
    }

    fun listActive(
        environment: EnvironmentId?,
        service: ServiceId?,
        permissions: ResourcePermissions,
    ) = list(
        permissions,
        ACTIVE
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
    ) = list(permissions, ACTIVE.and(DEPLOYMENTS.TENANT.eq(tenant.uuid)))

    fun activeDeployments(
        server: ServerId,
        permissions: ResourcePermissions,
    ) = list(permissions, ACTIVE.and(onServer(server)))

    fun deploymentsToDestroy(
        server: ServerId,
        permissions: ResourcePermissions,
    ) = list(permissions, DESTROYING.and(onServer(server)))

    fun activeDeployments(permissions: ResourcePermissions) = listActive(null, null, permissions)

    fun hasActiveDeployment(
        environment: EnvironmentId,
        service: ServiceId,
        permissions: ResourcePermissions,
    ) = activeDeployment(environment, service, permissions) != null

    fun isActive(
        deployment: DeploymentId,
        permissions: ResourcePermissions,
    ) = list(permissions, ACTIVE.and(DEPLOYMENTS.ID.eq(deployment.uuid))).isNotEmpty()

    fun previousDeployment(
        id: DeploymentId,
        permissions: ResourcePermissions,
    ): DeploymentEntity? = list(permissions, DEPLOYMENTS.SUPERSEDED_BY.eq(id.uuid)).singleOrNull()

    fun hasInstanceOn(
        deployment: DeploymentResourceId,
        server: ServerId,
    ): Boolean =
        dsl.fetchExists(
            DEPLOYMENTS
                .join(DEPLOYMENT_INSTANCES)
                .on(DEPLOYMENT_INSTANCES.DEPLOYMENT.eq(DEPLOYMENTS.ID)),
            DEPLOYMENTS.RESOURCE_ID
                .eq(deployment.id)
                .and(DEPLOYMENT_INSTANCES.SERVER.eq(server.uuid)),
        )

    private fun linkingService(deployment: DeploymentEntity): ServiceName? =
        dsl
            .select(SERVICES.NAME)
            .from(SERVICE_LINKS)
            .join(DEPLOYMENTS)
            .on(DEPLOYMENTS.SERVICE.eq(SERVICE_LINKS.SERVICE).and(DEPLOYMENTS.VERSION.eq(SERVICE_LINKS.VERSION)))
            .join(SERVICES)
            .on(SERVICES.ID.eq(SERVICE_LINKS.SERVICE))
            .where(
                SERVICE_LINKS.TARGET
                    .eq(deployment.service.id.uuid)
                    .and(DEPLOYMENTS.ENVIRONMENT.eq(deployment.environment.id.uuid))
                    .and(ACTIVE),
            ).orderBy(SERVICES.NAME)
            .limit(1)
            .fetchOne(SERVICES.NAME)
            ?.let(::ServiceName)

    @Transactional
    fun requestDeletion(
        id: DeploymentId,
        permissions: ResourcePermissions,
        ignoreLinks: Boolean = false,
    ): DeploymentDeletionResult {
        val deployment = get(id, permissions) ?: return DeploymentDeletionResult.NotFound

        dsl
            .selectFrom(SERVICES)
            .where(SERVICES.ID.eq(deployment.service.id.uuid))
            .forUpdate()
            .fetchOne()

        val row =
            dsl
                .selectFrom(DEPLOYMENTS)
                .where(DEPLOYMENTS.ID.eq(id.uuid))
                .forUpdate()
                .fetchOne() ?: return DeploymentDeletionResult.NotFound

        if (row.supersededBy != null || row.deleted != null) return DeploymentDeletionResult.NotActive
        if (row.deletionRequested != null) return DeploymentDeletionResult.AlreadyRequested

        if (dsl.fetchExists(TAKEOUTS, TAKEOUTS.DEPLOYMENT.eq(id.uuid).and(TAKEOUTS.PENDING.isTrue))) {
            return DeploymentDeletionResult.TakeoutPending
        }

        if (!ignoreLinks) {
            linkingService(deployment)?.let { return DeploymentDeletionResult.Linked(it) }
        }

        val now = modelNow()
        dsl
            .update(DEPLOYMENTS)
            .set(DEPLOYMENTS.DELETION_REQUESTED, now)
            .set(DEPLOYMENTS.UPDATED, now)
            .where(DEPLOYMENTS.ID.eq(id.uuid))
            .execute()

        return DeploymentDeletionResult.Requested
    }

    @Transactional
    fun markDeleted(id: DeploymentId): DeploymentDeletionCompletion {
        val now = modelNow()
        val marked =
            dsl
                .update(DEPLOYMENTS)
                .set(DEPLOYMENTS.DELETED, now)
                .set(DEPLOYMENTS.UPDATED, now)
                .where(DEPLOYMENTS.ID.eq(id.uuid))
                .and(DEPLOYMENTS.DELETION_REQUESTED.isNotNull)
                .and(DEPLOYMENTS.DELETED.isNull)
                .execute() == 1

        if (!marked) {
            return DeploymentDeletionCompletion.NOT_MARKED
        }

        val requested =
            instances
                .list(id)
                .map { it.server.id }
                .distinct()
                .filter { servers.requestDeletion(it) == ServerDeletionResult.Requested }

        return DeploymentDeletionCompletion(marked = true, servers = requested)
    }

    companion object {
        val ACTIVE: Condition = DEPLOYMENTS.SUPERSEDED_BY.isNull.and(DEPLOYMENTS.DELETED.isNull)

        val DESTROYING: Condition = ACTIVE.and(DEPLOYMENTS.DELETION_REQUESTED.isNotNull)

        private fun onServer(server: ServerId): Condition =
            DEPLOYMENTS.ID.`in`(
                DSL
                    .select(DEPLOYMENT_INSTANCES.DEPLOYMENT)
                    .from(DEPLOYMENT_INSTANCES)
                    .where(DEPLOYMENT_INSTANCES.SERVER.eq(server.uuid)),
            )
    }
}
