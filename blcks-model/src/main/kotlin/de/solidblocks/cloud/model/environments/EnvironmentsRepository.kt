package de.solidblocks.cloud.model.environments

import de.solidblocks.base.SolidblocksLimitsConfiguration
import de.solidblocks.base.entities.EntityName
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.EnvironmentName
import de.solidblocks.base.entities.EnvironmentResourceId
import de.solidblocks.base.entities.LogsProjectId
import de.solidblocks.base.entities.TenantId
import de.solidblocks.cloud.model.BaseNamedRepository
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.ModelConstants.newResourceId
import de.solidblocks.cloud.model.db.tables.references.DEPLOYMENTS
import de.solidblocks.cloud.model.db.tables.references.ENVIRONMENTS
import de.solidblocks.cloud.model.db.tables.references.SERVERS
import de.solidblocks.cloud.model.db.tables.references.SERVICES
import de.solidblocks.cloud.model.db.tables.references.TENANTS
import de.solidblocks.cloud.model.deployments.DeploymentsRepository
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.servers.ServersRepository
import de.solidblocks.cloud.model.status.EntityHealthRepository
import de.solidblocks.cloud.model.status.EntityStatusRepository
import de.solidblocks.cloud.model.tenants.toTenantEntityReference
import org.jooq.Condition
import org.jooq.DSLContext
import org.jooq.impl.DSL
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional

@Repository
class EnvironmentsRepository(
    dsl: DSLContext,
    val entityHealthRepository: EntityHealthRepository,
    val entityStatusRepository: EntityStatusRepository,
    private val limits: SolidblocksLimitsConfiguration,
) : BaseNamedRepository<EnvironmentEntity, EnvironmentId, EnvironmentName>(dsl) {
    override fun list(
        permissions: ResourcePermissions,
        filter: Condition?,
        limit: Int?,
    ) = dsl
        .selectFrom(
            ENVIRONMENTS
                .leftJoin(TENANTS)
                .on(ENVIRONMENTS.TENANT.eq(TENANTS.ID))
                .leftJoin(entityHealthRepository.latestPerEntity(ENVIRONMENTS.ID))
                .on(DSL.trueCondition())
                .leftJoin(entityStatusRepository.latestPerEntity(ENVIRONMENTS.ID))
                .on(DSL.trueCondition()),
        ).where(
            DSL
                .noCondition()
                .and(filter)
                .and(
                    createPermissionConditions(
                        permissions.permissions,
                        tenants = TENANTS,
                        environments = ENVIRONMENTS,
                    ),
                ),
        ).orderBy(ENVIRONMENTS.NAME.asc())
        .apply { limit?.let { this.limit(it) } }
        .fetch()
        .map {
            EnvironmentEntity(
                id = EnvironmentId(it.get(ENVIRONMENTS.ID)!!),
                resourceId = EnvironmentResourceId(it.get(ENVIRONMENTS.RESOURCE_ID)!!),
                logsProjectId = LogsProjectId(it.get(ENVIRONMENTS.LOGS_PROJECT_ID)!!),
                name = EnvironmentName(it.get(ENVIRONMENTS.NAME)!!),
                tenant = it.toTenantEntityReference(),
                publicDefault = it.get(ENVIRONMENTS.PUBLIC_DEFAULT)!!,
                health = entityHealthRepository.toHealthOrDefault(it, it.get(ENVIRONMENTS.ID)!!),
                status = entityStatusRepository.toStatusOrDefault(it, it.get(ENVIRONMENTS.ID)!!, EnvironmentStatus.unknown),
                created = it.get(ENVIRONMENTS.CREATED)!!.toInstant(),
                deletionRequested = it.get(ENVIRONMENTS.DELETION_REQUESTED)?.toInstant(),
                deleted = it.get(ENVIRONMENTS.DELETED)?.toInstant(),
            )
        }

    /**
     * Records that a tenant asked for the environment to be deleted; the reconcile loop sets
     * `deleted` when it is done. Refused while the environment holds a server or a deployed
     * service: a deployment goes before its server, a server before its environment.
     *
     * The environment row is taken `FOR UPDATE` until commit. A server or deployment arriving here
     * waits on that, because its insert holds the target `FOR KEY SHARE`, which only `FOR UPDATE`
     * conflicts with.
     */
    @Transactional
    fun requestDeletion(
        id: EnvironmentId,
        permissions: ResourcePermissions,
    ): EnvironmentDeletionResult {
        get(id, permissions) ?: return EnvironmentDeletionResult.NotFound

        val row =
            dsl
                .selectFrom(ENVIRONMENTS)
                .where(ENVIRONMENTS.ID.eq(id.uuid))
                .forUpdate()
                .fetchOne() ?: return EnvironmentDeletionResult.NotFound

        if (row.deleted != null) return EnvironmentDeletionResult.NotActive
        if (row.deletionRequested != null) return EnvironmentDeletionResult.AlreadyRequested

        // A machine that is being destroyed still counts: it is there until its own destroy is
        // through, and the environment's resources are what it stands on.
        if (dsl.fetchExists(SERVERS, SERVERS.ENVIRONMENT.eq(id.uuid).and(ServersRepository.ACTIVE))) {
            return EnvironmentDeletionResult.HasServers
        }

        if (dsl.fetchExists(DEPLOYMENTS, DEPLOYMENTS.ENVIRONMENT.eq(id.uuid).and(DeploymentsRepository.ACTIVE))) {
            return EnvironmentDeletionResult.HasDeployments
        }

        val now = modelNow()
        dsl
            .update(ENVIRONMENTS)
            .set(ENVIRONMENTS.DELETION_REQUESTED, now)
            .set(ENVIRONMENTS.UPDATED, now)
            .where(ENVIRONMENTS.ID.eq(id.uuid))
            .execute()

        return EnvironmentDeletionResult.Requested
    }

    /**
     * Records that the destroy went through and the row is history. Only an environment with a
     * deletion request that is not yet deleted takes it, so a second destroy run moves nothing.
     * Returns whether the row was marked.
     */
    fun markDeleted(id: EnvironmentId): Boolean {
        val now = modelNow()
        return dsl
            .update(ENVIRONMENTS)
            .set(ENVIRONMENTS.DELETED, now)
            .set(ENVIRONMENTS.UPDATED, now)
            .where(ENVIRONMENTS.ID.eq(id.uuid))
            .and(ENVIRONMENTS.DELETION_REQUESTED.isNotNull)
            .and(ENVIRONMENTS.DELETED.isNull)
            .execute() == 1
    }

    /**
     * The names of the servers that keep the environment [id] from being deleted: the active ones,
     * which [requestDeletion] counts. For the refusal to name what has to go first.
     */
    fun activeServerNames(id: EnvironmentId): List<String> =
        dsl
            .select(SERVERS.NAME)
            .from(SERVERS)
            .where(SERVERS.ENVIRONMENT.eq(id.uuid).and(ServersRepository.ACTIVE))
            .orderBy(SERVERS.NAME)
            .fetch(SERVERS.NAME)
            .filterNotNull()

    /**
     * The names of the services with an active deployment in the environment [id], which keep it
     * from being deleted ([requestDeletion]). For the refusal to name what has to go first.
     */
    fun deployedServiceNames(id: EnvironmentId): List<String> =
        dsl
            .selectDistinct(SERVICES.NAME)
            .from(DEPLOYMENTS)
            .join(SERVICES)
            .on(SERVICES.ID.eq(DEPLOYMENTS.SERVICE))
            .where(DEPLOYMENTS.ENVIRONMENT.eq(id.uuid).and(DeploymentsRepository.ACTIVE))
            .orderBy(SERVICES.NAME)
            .fetch(SERVICES.NAME)
            .filterNotNull()

    companion object {
        /** An environment that still holds its resources: not deleted. One merely requested is still active. */
        val ACTIVE: Condition = ENVIRONMENTS.DELETED.isNull
    }

    /**
     * Adds an environment to [tenant], or says why it added none.
     *
     * The two refusals are decided here rather than by a caller's own read, because only a read
     * that cannot be overtaken can decide them. The tenant row is taken `FOR NO KEY UPDATE` first,
     * which orders the creates of one tenant against each other, so the count and the name below
     * are read from a state no concurrent create can still change.
     *
     * `FOR NO KEY UPDATE` and not `FOR UPDATE`: every insert of a row that references the tenant
     * takes `FOR KEY SHARE` on it to hold its foreign key, and `FOR UPDATE` conflicts with that, so
     * it would stop every other write of the tenant for as long as this transaction runs. `FOR NO
     * KEY UPDATE` conflicts only with itself and above, which is exactly the pair of creates that
     * has to be ordered.
     *
     * Both refusals count only environments that are not deleted: a deleted one holds no resources,
     * so it takes neither a slot nor its name with it. `idx_environments_tenant_name` is partial
     * over the same condition and is the backstop under the lock.
     */
    @Transactional
    fun create(
        tenant: TenantId,
        name: String,
        publicDefault: Boolean,
        permissions: ResourcePermissions,
    ): EnvironmentCreationResult {
        EntityName.requireValid(name)

        dsl
            .selectFrom(TENANTS)
            .where(TENANTS.ID.eq(tenant.uuid))
            .forNoKeyUpdate()
            .fetchOne()

        // Reported before the name: a full tenant takes no environment whatever it is called.
        val held =
            dsl.fetchCount(ENVIRONMENTS, ENVIRONMENTS.TENANT.eq(tenant.uuid).and(ACTIVE))
        if (held >= limits.environmentsPerTenant) {
            return EnvironmentCreationResult.LimitReached
        }

        if (dsl.fetchExists(
                ENVIRONMENTS,
                ENVIRONMENTS.TENANT
                    .eq(tenant.uuid)
                    .and(ENVIRONMENTS.NAME.eq(name))
                    .and(ACTIVE),
            )
        ) {
            return EnvironmentCreationResult.NameTaken
        }

        val id = EnvironmentId(newId())

        if (publicDefault) {
            dsl
                .update(ENVIRONMENTS)
                .set(ENVIRONMENTS.PUBLIC_DEFAULT, false)
                .where(ENVIRONMENTS.TENANT.eq(tenant.uuid).and(ENVIRONMENTS.PUBLIC_DEFAULT.eq(true)))
                .execute()
        }

        dsl
            .insertInto(ENVIRONMENTS)
            .columns(
                ENVIRONMENTS.ID,
                ENVIRONMENTS.RESOURCE_ID,
                ENVIRONMENTS.NAME,
                ENVIRONMENTS.CREATED,
                ENVIRONMENTS.PUBLIC_DEFAULT,
                ENVIRONMENTS.TENANT,
            ).values(
                id.uuid,
                newResourceId(),
                name,
                modelNow(),
                publicDefault,
                tenant.uuid,
            ).execute()

        return EnvironmentCreationResult.Created(
            checkNotNull(get(id, permissions)) {
                "created environment ${id.uuid} is not visible with the given permissions"
            },
        )
    }

    override fun get(
        id: EnvironmentId,
        permissions: ResourcePermissions,
    ): EnvironmentEntity? = list(permissions, ENVIRONMENTS.ID.eq(id.uuid)).singleOrNull()

    /**
     * A name reaches one environment at a time, so a lookup by name reads only those that are not
     * deleted: a deleted environment gives its name back, and the one that took it is meant here.
     * Without the condition the two would both match, and this would report the name as ambiguous.
     */
    override fun get(
        name: EnvironmentName,
        permissions: ResourcePermissions,
    ): EnvironmentEntity? = list(permissions, ENVIRONMENTS.NAME.eq(name.name).and(ACTIVE)).singleByName(name)

    /**
     * The environments the tenant holds now. Deleted ones are left out: they hold no bucket, no
     * network and no jobs, so nothing that reads this list - the console, the proxy configuration,
     * the environment limit - has anything to do with them.
     *
     * [get] by id is the way to reach a deleted environment; the destroy that closes one needs it.
     */
    fun list(
        tenant: TenantId,
        permissions: ResourcePermissions,
    ) = list(permissions, ENVIRONMENTS.TENANT.eq(tenant.uuid).and(ACTIVE))

    /**
     * Every environment that still holds its resources, across all tenants. What the jobs are built
     * from after a restart: a deleted environment has nothing left to reconcile.
     */
    fun listActive(permissions: ResourcePermissions) = list(permissions, ACTIVE)

    /**
     * The environments with these ids in one read, deleted ones included as [get] by id has them.
     * What a listing of servers indexes, rather than reading the environment of each row.
     */
    fun list(
        ids: Collection<EnvironmentId>,
        permissions: ResourcePermissions,
    ): List<EnvironmentEntity> = if (ids.isEmpty()) emptyList() else list(permissions, ENVIRONMENTS.ID.`in`(ids.map { it.uuid }))

    /** The tenant's environment of that name; see [get] by name for why deleted ones are skipped. */
    fun get(
        tenant: TenantId,
        name: EnvironmentName,
        permissions: ResourcePermissions,
    ) = list(
        permissions,
        ENVIRONMENTS.NAME
            .eq(name.name)
            .and(ENVIRONMENTS.TENANT.eq(tenant.uuid))
            .and(ACTIVE),
    ).singleOrNull()

    fun get(
        resourceId: EnvironmentResourceId,
        permissions: ResourcePermissions,
    ) = list(permissions, ENVIRONMENTS.RESOURCE_ID.eq(resourceId.id)).singleOrNull()
}
