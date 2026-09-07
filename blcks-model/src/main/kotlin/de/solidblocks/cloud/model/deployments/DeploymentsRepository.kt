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
import de.solidblocks.cloud.model.db.tables.references.DEPLOYMENTS
import de.solidblocks.cloud.model.db.tables.references.DEPLOYMENT_INSTANCES
import de.solidblocks.cloud.model.db.tables.references.ENTITY_STATUS
import de.solidblocks.cloud.model.db.tables.references.ENVIRONMENTS
import de.solidblocks.cloud.model.db.tables.references.RESOURCE_GROUPS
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
) : BaseRepository<DeploymentEntity, DeploymentId>(dsl) {
    /**
     * Creates a deployment of [service] into [environment] at [version].
     *
     * The machine is not passed in: it is read from the service environment, which is where a pair
     * is pinned to one and where that stays. `deployments.server` is the record of what this
     * rollout ran on - written from the pin, never read back to decide it - so a superseded
     * deployment still says which machine it used. A pair that is not pinned deploys onto no
     * machine; a pair that is not there is refused, as `fk_deployments_service_environment` would.
     *
     * Refused, too, while the active deployment's undeploy was asked for: superseding it would
     * strand the request on a row nothing reconciles, and the destroy would never run.
     * `DeploymentService` refuses that first with its own error; this is the safety net.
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
        slots.forEach { instances.create(id, it.server.id, it.role, it.index) }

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

        // One tenant for both sides: the composite foreign keys on deployments.tenant hold the
        // environment and the service to it, so a single join names the tenant of the whole row.
        val joins =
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
                    ),
                )

        val rows =
            dsl
                .selectFrom(joins)
                .where(where)
                .orderBy(DEPLOYMENTS.CREATED.asc())
                .apply { limit?.let { this.limit(it) } }
                .fetch()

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
    ) = list(
        permissions,
        ACTIVE.and(
            DEPLOYMENTS.ID.`in`(
                DSL
                    .select(DEPLOYMENT_INSTANCES.DEPLOYMENT)
                    .from(DEPLOYMENT_INSTANCES)
                    .where(DEPLOYMENT_INSTANCES.SERVER.eq(server.uuid)),
            ),
        ),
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
    ) = list(permissions, ACTIVE.and(DEPLOYMENTS.ID.eq(deployment.uuid))).isNotEmpty()

    fun previousDeployment(
        id: DeploymentId,
        permissions: ResourcePermissions,
    ): DeploymentEntity? = list(permissions, DEPLOYMENTS.SUPERSEDED_BY.eq(id.uuid)).singleOrNull()

    /**
     * Records that a tenant asked for the deployment to be undeployed; the reconcile loop does the
     * rest and sets `deleted` when it is done. Only an active deployment holds resources, so only
     * one is a candidate. Refused while a takeout of the deployment is pending or running - the
     * export reads what the destroy would remove - and while another service's configuration
     * version links to this deployment's service, the rule a service delete applies.
     *
     * Two rows are taken `FOR UPDATE` and held until commit, the service first and then the
     * deployment - the order [create] takes them in. The service is what a link being written
     * waits on: it holds its target `FOR KEY SHARE` (see [ServicesRepository.lockCurrent]), and
     * only `FOR UPDATE` conflicts with that. The deployment is what a takeout's insert and a
     * superseding [create] wait on. So neither a link, a takeout nor a redeploy can arrive between
     * the checks and the write.
     */
    @Transactional
    fun requestDeletion(
        id: DeploymentId,
        permissions: ResourcePermissions,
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

        if (dsl.fetchExists(SERVICE_LINKS, SERVICE_LINKS.TARGET.eq(deployment.service.id.uuid))) {
            return DeploymentDeletionResult.Linked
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
     * Records that the undeploy is complete: every resource the deployment held is gone, and the
     * row is history from here on. Only a deployment whose deletion was requested and is not yet
     * marked deleted takes it - the destroy job is what calls this, and a second run of it after
     * the first went through must not move the timestamp. Returns whether the row was marked.
     */
    fun markDeleted(id: DeploymentId): Boolean {
        val now = modelNow()
        return dsl
            .update(DEPLOYMENTS)
            .set(DEPLOYMENTS.DELETED, now)
            .set(DEPLOYMENTS.UPDATED, now)
            .where(DEPLOYMENTS.ID.eq(id.uuid))
            .and(DEPLOYMENTS.DELETION_REQUESTED.isNotNull)
            .and(DEPLOYMENTS.DELETED.isNull)
            .execute() == 1
    }

    companion object {
        /**
         * The deployment a service runs in an environment now: not superseded by a newer one, and
         * not deleted. A deployment merely requested for deletion is still active - it holds its
         * resources until the destroy is complete.
         */
        val ACTIVE: Condition = DEPLOYMENTS.SUPERSEDED_BY.isNull.and(DEPLOYMENTS.DELETED.isNull)
    }
}
