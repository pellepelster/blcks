package de.solidblocks.cloud.model.takeouts

import de.solidblocks.base.entities.DeploymentId
import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.base.entities.ResourceGroupId
import de.solidblocks.base.entities.ResourceGroupName
import de.solidblocks.base.entities.ResourceGroupResourceId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.ServiceName
import de.solidblocks.base.entities.ServiceResourceId
import de.solidblocks.base.entities.TakeoutId
import de.solidblocks.base.entities.TakeoutResourceId
import de.solidblocks.cloud.model.BaseRepository
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.ModelConstants.newResourceId
import de.solidblocks.cloud.model.Page
import de.solidblocks.cloud.model.db.tables.references.DEPLOYMENTS
import de.solidblocks.cloud.model.db.tables.references.ENTITY_STATUS
import de.solidblocks.cloud.model.db.tables.references.ENVIRONMENTS
import de.solidblocks.cloud.model.db.tables.references.RESOURCE_GROUPS
import de.solidblocks.cloud.model.db.tables.references.SERVICES
import de.solidblocks.cloud.model.db.tables.references.TAKEOUTS
import de.solidblocks.cloud.model.db.tables.references.TENANTS
import de.solidblocks.cloud.model.environments.toEnvironmentEntityReference
import de.solidblocks.cloud.model.references.DeploymentEntityReference
import de.solidblocks.cloud.model.references.ResourceGroupEntityReference
import de.solidblocks.cloud.model.references.ServiceEntityReference
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.status.EntityStatusRepository
import de.solidblocks.cloud.model.tenants.toTenantEntityReference
import org.jooq.Condition
import org.jooq.DSLContext
import org.jooq.impl.DSL
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.time.OffsetDateTime

@Repository
class TakeoutsRepository(
    dsl: DSLContext,
    private val entityStatusRepository: EntityStatusRepository,
) : BaseRepository<TakeoutEntity, TakeoutId>(dsl) {
    /**
     * Throws when the deployment already has an unfinished takeout, which
     * `idx_takeouts_deployment_pending` enforces, so two racing requests cannot both insert.
     * Callers turn the violation into the pending takeout.
     *
     * Only an active deployment holds data to export, and one with an undeploy request is about to
     * lose it, so both are refused. The deployment row is held `FOR KEY SHARE`, which a deletion
     * request's `FOR UPDATE` waits on. `TakeoutService` refuses first; this is the safety net.
     */
    @Transactional
    fun create(
        deployment: DeploymentId,
        permissions: ResourcePermissions,
    ): TakeoutEntity {
        val row =
            checkNotNull(
                dsl
                    .selectFrom(DEPLOYMENTS)
                    .where(DEPLOYMENTS.ID.eq(deployment.uuid))
                    .forKeyShare()
                    .fetchOne(),
            ) { "deployment ${deployment.uuid} does not exist" }
        check(row.supersededBy == null && row.deleted == null) {
            "deployment ${deployment.uuid} is not active and holds nothing to take out"
        }
        check(row.deletionRequested == null) {
            "deployment ${deployment.uuid} is being undeployed and cannot be taken out"
        }

        val id = TakeoutId(newId())

        dsl
            .insertInto(
                TAKEOUTS,
                TAKEOUTS.ID,
                TAKEOUTS.RESOURCE_ID,
                TAKEOUTS.DEPLOYMENT,
                TAKEOUTS.PENDING,
                TAKEOUTS.CREATED,
            ).values(
                id.uuid,
                newResourceId(),
                deployment.uuid,
                true,
                modelNow(),
            ).execute()

        entityStatusRepository.updateStatus(id, TakeoutStatus.created)

        return checkNotNull(get(id, permissions)) {
            "created takeout ${id.uuid} is not visible with the given permissions"
        }
    }

    /**
     * The one query; every accessor below narrows it with a filter. A deployment's tenant is the
     * tenant of its service and environment alike, so a takeout is read under that one tenant.
     */
    private fun joins() =
        TAKEOUTS
            .join(DEPLOYMENTS)
            .on(TAKEOUTS.DEPLOYMENT.eq(DEPLOYMENTS.ID))
            .join(SERVICES)
            .on(DEPLOYMENTS.SERVICE.eq(SERVICES.ID))
            .join(RESOURCE_GROUPS)
            .on(SERVICES.RESOURCE_GROUP.eq(RESOURCE_GROUPS.ID))
            .join(ENVIRONMENTS)
            .on(DEPLOYMENTS.ENVIRONMENT.eq(ENVIRONMENTS.ID))
            .join(TENANTS)
            .on(DEPLOYMENTS.TENANT.eq(TENANTS.ID))
            .leftJoin(entityStatusRepository.latestPerEntity(TAKEOUTS.ID))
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
    ): List<TakeoutEntity> =
        dsl
            .selectFrom(joins())
            .where(where(permissions, filter))
            .orderBy(ORDER)
            .apply { limit?.let { this.limit(it) } }
            .fetch()
            .map { it.toTakeoutEntity(entityStatusRepository) }

    /** One page of the takeouts [filter] matches, newest first, in the order [ORDER] fixes. */
    fun page(
        permissions: ResourcePermissions,
        filter: Condition?,
        page: Int,
        pageSize: Int,
    ): Page<TakeoutEntity> {
        val where = where(permissions, filter)

        return pageOf(
            page,
            pageSize,
            count = { dsl.fetchCount(joins(), where) },
            window = { limit, offset ->
                dsl
                    .selectFrom(joins())
                    .where(where)
                    .orderBy(ORDER)
                    .limit(limit)
                    .offset(offset)
                    .fetch()
                    .map { it.toTakeoutEntity(entityStatusRepository) }
            },
        )
    }

    override fun get(
        id: TakeoutId,
        permissions: ResourcePermissions,
    ) = list(permissions, TAKEOUTS.ID.eq(id.uuid)).singleOrNull()

    fun list(
        deployment: DeploymentId,
        permissions: ResourcePermissions,
    ) = list(permissions, TAKEOUTS.DEPLOYMENT.eq(deployment.uuid))

    /** Every takeout of the service, across all of its deployments - a redeploy does not hide them. */
    fun list(
        service: ServiceId,
        permissions: ResourcePermissions,
    ) = list(permissions, DEPLOYMENTS.SERVICE.eq(service.uuid))

    /**
     * The deployment's unfinished takeout, if it has one; at most one by index. Read off `pending`
     * rather than the status, because that is the column the index enforces.
     */
    fun pending(
        deployment: DeploymentId,
        permissions: ResourcePermissions,
    ) = list(
        permissions,
        TAKEOUTS.DEPLOYMENT.eq(deployment.uuid).and(TAKEOUTS.PENDING.isTrue),
    ).singleOrNull()

    fun listExpirable(
        before: OffsetDateTime,
        permissions: ResourcePermissions,
    ) = list(
        permissions,
        latestStatusIs(TakeoutStatus.finished).and(TAKEOUTS.FINISHED.lessThan(before)),
    )

    /**
     * Takeouts left running by a process that died. Without reclaiming these the pending
     * index would block the deployment from ever requesting another one.
     */
    fun listStaleRunning(
        before: OffsetDateTime,
        permissions: ResourcePermissions,
    ) = list(
        permissions,
        latestStatusIs(TakeoutStatus.running).and(TAKEOUTS.STARTED.lessThan(before)),
    )

    /** The joined newest status row, for filtering a list on the value the takeout is in now. */
    private fun latestStatusIs(status: TakeoutStatus) =
        entityStatusRepository.latestFields
            .field(ENTITY_STATUS.STATUS)!!
            .eq(status.name)

    @Transactional
    fun markRunning(id: TakeoutId) =
        transition(id, from = TakeoutStatus.created, to = TakeoutStatus.running) {
            it.set(TAKEOUTS.STARTED, modelNow())
        }

    @Transactional
    fun markFinished(
        id: TakeoutId,
        sizeBytes: Long,
        sha256: String,
    ) = transition(id, from = TakeoutStatus.running, to = TakeoutStatus.finished) {
        it
            .set(TAKEOUTS.SIZE_BYTES, sizeBytes)
            .set(TAKEOUTS.SHA256, sha256)
            .set(TAKEOUTS.FINISHED, modelNow())
    }

    @Transactional
    fun markFailed(
        id: TakeoutId,
        error: String,
    ) = transition(id, from = TakeoutStatus.running, to = TakeoutStatus.failed) {
        it
            .set(TAKEOUTS.ERROR, error.take(MAX_ERROR_LENGTH))
            .set(TAKEOUTS.FINISHED, modelNow())
    }

    /** Drops what described the file; the row stays as a record that the takeout existed. */
    @Transactional
    fun markExpired(id: TakeoutId) =
        transition(id, from = TakeoutStatus.finished, to = TakeoutStatus.expired) {
            it.setNull(TAKEOUTS.SIZE_BYTES).setNull(TAKEOUTS.SHA256)
        }

    /**
     * Compare-and-set over two tables: the takeout's own columns and its row in the append-only
     * `entity_status`, which carries no conditional update. `for update` on the takeout row
     * replaces it, so two workers queue and the loser reads what the winner wrote.
     *
     * The callers are annotated rather than this method: a private call inside the bean does not
     * pass the proxy, so the transaction is opened one level up.
     */
    private fun transition(
        id: TakeoutId,
        from: TakeoutStatus,
        to: TakeoutStatus,
        extra: (org.jooq.UpdateSetMoreStep<*>) -> org.jooq.UpdateSetMoreStep<*> = { it },
    ): Boolean {
        dsl
            .selectFrom(TAKEOUTS)
            .where(TAKEOUTS.ID.eq(id.uuid))
            .forUpdate()
            .fetchOne() ?: return false

        if (entityStatusRepository.latest(id.uuid)?.status != from.name) {
            return false
        }

        entityStatusRepository.updateStatus(id, to)

        extra(
            dsl
                .update(TAKEOUTS)
                .set(TAKEOUTS.PENDING, to in TakeoutStatus.PENDING)
                .set(TAKEOUTS.UPDATED, modelNow()),
        ).where(TAKEOUTS.ID.eq(id.uuid))
            .execute()

        return true
    }

    companion object {
        /**
         * A total order over the takeouts, newest first. `created` alone can tie, so the id settles
         * it; without a total order two reads of one page can answer different rows.
         */
        private val ORDER = listOf(TAKEOUTS.CREATED.desc(), TAKEOUTS.ID.desc())

        private const val MAX_ERROR_LENGTH = 4096
    }
}

fun org.jooq.Record.toTakeoutEntity(entityStatusRepository: EntityStatusRepository): TakeoutEntity =
    TakeoutEntity(
        id = TakeoutId(get(TAKEOUTS.ID)!!),
        resourceId = TakeoutResourceId(get(TAKEOUTS.RESOURCE_ID)!!),
        deployment =
            DeploymentEntityReference(
                DeploymentId(get(DEPLOYMENTS.ID)!!),
                DeploymentResourceId(get(DEPLOYMENTS.RESOURCE_ID)!!),
            ),
        service =
            ServiceEntityReference(
                ServiceId(get(SERVICES.ID)!!),
                ServiceResourceId(get(SERVICES.RESOURCE_ID)!!),
                ServiceName(get(SERVICES.NAME)!!),
                get(SERVICES.TYPE)!!,
                get(SERVICES.VERSION)!!,
                ResourceGroupEntityReference(
                    ResourceGroupId(get(RESOURCE_GROUPS.ID)!!),
                    ResourceGroupResourceId(get(RESOURCE_GROUPS.RESOURCE_ID)!!),
                    ResourceGroupName(get(RESOURCE_GROUPS.NAME)!!),
                    toTenantEntityReference(),
                ),
            ),
        environment = toEnvironmentEntityReference(),
        status = entityStatusRepository.toStatusOrDefault(this, get(TAKEOUTS.ID)!!, TakeoutStatus.unknown),
        sizeBytes = get(TAKEOUTS.SIZE_BYTES),
        sha256 = get(TAKEOUTS.SHA256),
        error = get(TAKEOUTS.ERROR),
        created = get(TAKEOUTS.CREATED)!!.toInstant(),
        started = get(TAKEOUTS.STARTED)?.toInstant(),
        finished = get(TAKEOUTS.FINISHED)?.toInstant(),
        updated = get(TAKEOUTS.UPDATED)?.toInstant(),
    )
