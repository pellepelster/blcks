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
    /**
     * The deployment that superseded this one, joined in under its own alias so one query answers
     * both rows. Held here rather than built per query, because the join and the row mapping have
     * to name the same alias.
     */
    private val superseded = DEPLOYMENTS.`as`("superseded")

    /**
     * Creates a deployment of [service] into [environment] at [version].
     *
     * The server is not passed in: it comes from the service environment, which is where a pair is
     * pinned. `deployments.server` records what this deployment ran on, written from the pin and
     * never read back, so a superseded deployment still says which server it used. An unpinned
     * pair deploys onto no server; a missing pair is refused.
     *
     * Refused while the active deployment's undeploy was asked for, because superseding it would
     * strand the request, and while a machine of the pair is being destroyed, because the rollout
     * would land on a machine that is going. The two cover the undeploy from the request until the
     * machine is gone. `DeploymentService` refuses both first; these are the safety net.
     */
    @Transactional
    fun create(
        service: ServiceId,
        environment: EnvironmentId,
        permissions: ResourcePermissions,
        version: Int,
    ): DeploymentEntity {
        // The tenant is the environment's; fk_deployments_service_tenant then holds the service
        // to the same one, so a deployment can never straddle two tenants.
        val tenant =
            checkNotNull(
                dsl
                    .select(ENVIRONMENTS.TENANT)
                    .from(ENVIRONMENTS)
                    .where(ENVIRONMENTS.ID.eq(environment.uuid))
                    .fetchOne(ENVIRONMENTS.TENANT),
            ) { "environment ${environment.uuid} does not exist" }

        // Mirrors the soft-delete guard in ServicesRepository.markDeleted: deployments may only
        // target current services, and only the environment's tenant's own. The service is held
        // open until commit, so it cannot be deleted under the deployment.
        check(services.lockCurrent(service, SERVICES.TENANT.eq(tenant))) {
            "deployments may only target existing non-deleted services of the environment's tenant"
        }

        // The pair, made by the first deployment before its row. Its machine is the only place one
        // is decided: a service stays on its server in an environment, so every rollout of the pair
        // lands on the one it is pinned to.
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

        // The deployment this one supersedes, held until commit so a deletion request cannot land
        // on it meanwhile - requestDeletion takes the same lock, in the same order: the service
        // (lockCurrent above), then the deployment.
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

        // The machines of the slots, held until commit so a delete request cannot land on one
        // meanwhile - `ServersRepository.requestDeletion` takes the same rows FOR UPDATE, and
        // `markDeleted` reaches them through it. After the deployment, which is the order those
        // two take, so the two transactions cannot deadlock.
        //
        // Only a machine that is going is refused: one that is already destroyed leaves its slot
        // vacant, which is the state a deployment after an undeploy starts from and brings a new
        // machine for. So the pair is refused from the delete request until the machine is gone.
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

        // One instance for each machine the pair is placed on. The rollout reaches the machines the
        // pair already has, so the placement is read and never decided here.
        //
        // A vacant slot has no machine to reach: its machine was destroyed by an undeploy and the
        // next one is not placed yet, so an instance for it would record a rollout on a machine
        // that is gone. `ServiceEnvironmentEntity.server` reads the placement the same way, and
        // `DeploymentService` fills the slot before it gets here.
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

    /**
     * One page of the deployments [filter] matches, newest first, which is the order a reader of a
     * list wants: the rollout that happened last is the one being watched.
     *
     * The order here is the reverse of [list], which is oldest first because its callers walk a
     * history. A page needs a total order, so the id settles a tie on `created`.
     */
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

        // The instances of every deployment on the page, in one query rather than one for each.
        // Joined in would multiply the row of a deployment by its machines.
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

    /**
     * The service's active deployments, by the name of the environment each runs in, which is the
     * order a reader of one row per environment expects. An environment name is unique within a
     * tenant, so the order is total.
     *
     * Ordered here rather than by the caller: a caller that cuts the answer into pages has to be
     * given an order it can rely on, not one it sorts back into shape afterwards.
     */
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

    /**
     * The deployments on [server] whose delete was asked for and has not gone through yet: the ones
     * a destroy job is still working on. Empty once the last one is marked deleted.
     */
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

    /**
     * Whether the deployment [deployment] names placed an instance on [server]: whether that
     * machine is one the deployment runs on. What a machine that reports for a deployment has to
     * be, and the only thing a caller that authenticated as a server may say about a deployment.
     *
     * Superseded and deleted deployments count. A destroy job provisions the deployment it removes,
     * and the last events of a run can arrive after a new deployment superseded it, so a report is
     * not limited to [ACTIVE]. Instance rows outlive the deployment; only the purge of a tenant
     * removes them.
     *
     * Takes no [ResourcePermissions]: the answer is a yes or a no about a deployment the caller
     * already named, so no row of another tenant can be read through it. The two columns are
     * indexed, which keeps this at two index lookups - a run reports an event for every task.
     */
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

    /**
     * A service whose active deployment in [deployment]'s environment links to its service, by
     * the configuration version that deployment rolled out with; null when none does. The first
     * by name when several do, so the refusal names one.
     */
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

    /**
     * Records that a tenant asked for the deployment to be undeployed; the reconcile loop sets
     * `deleted` when it is done. Only an active deployment holds resources. Refused while a takeout
     * is pending or running, and while a service that links to this one runs beside it: an active
     * deployment in the same environment whose configuration version holds the link. A link in a
     * version that runs nowhere, or only in another environment, reads nothing from this
     * deployment and does not refuse.
     *
     * Two rows are taken `FOR UPDATE` until commit, the service then the deployment, the order
     * [create] uses. A takeout insert and a superseding [create] wait on the deployment, so neither
     * arrives between the checks and the write. A rollout of the linking service locks its own
     * rows, not this service's; the rollout's placement check reads this deployment as still
     * active until the request is written, so the two can cross. The linking service then starts
     * against a target that is on its way out, which its health check reports.
     *
     * [ignoreLinks] is for the tenant delete, which asks for every deployment of a tenant at once
     * (see [de.solidblocks.core.tenant.TenantDeletionStep]). A link refuses an undeploy so that the
     * linking service does not lose the target it reads its variables from. Every service of the
     * tenant goes as well, so there the refusal protects nothing and only makes the order
     * undecidable, because two services can link to each other.
     */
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

    /**
     * Records that the undeploy is complete and the row is history, and asks for the machines it
     * leaves behind. Only a deployment with a deletion request that is not yet deleted takes it,
     * so a second destroy run does not move the timestamp.
     *
     * A machine is made for a deployment and named after it, so it goes when nothing is deployed
     * on it any more: every machine of this deployment's instances that no other active deployment
     * uses gets its own delete request here. [ServersRepository.requestDeletion] does the counting,
     * and the deployment is no longer active by then, so it does not hold its own machine back.
     *
     * One transaction, because the two writes are one step of the undeploy. A [create] that read
     * the pair between them would find the machine untouched and land a rollout on one that is
     * about to be destroyed.
     *
     * The lock order is the deployment and then its machines, which is the order [create] takes.
     */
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
        /**
         * The deployment a service runs in an environment now: not superseded and not deleted. One
         * merely requested for deletion is still active and holds its resources.
         */
        val ACTIVE: Condition = DEPLOYMENTS.SUPERSEDED_BY.isNull.and(DEPLOYMENTS.DELETED.isNull)

        /**
         * The deployment a destroy job still has work on: the delete was asked for, and the row is
         * not marked deleted yet. The same window in which the destroy job runs and is not done.
         */
        val DESTROYING: Condition = ACTIVE.and(DEPLOYMENTS.DELETION_REQUESTED.isNotNull)

        /** The deployments that placed an instance on [server]. */
        private fun onServer(server: ServerId): Condition =
            DEPLOYMENTS.ID.`in`(
                DSL
                    .select(DEPLOYMENT_INSTANCES.DEPLOYMENT)
                    .from(DEPLOYMENT_INSTANCES)
                    .where(DEPLOYMENT_INSTANCES.SERVER.eq(server.uuid)),
            )
    }
}
