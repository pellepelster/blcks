package de.solidblocks.cloud.model.takeouts

import de.solidblocks.cloud.model.BaseRepository
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.ModelConstants.newResourceId
import de.solidblocks.cloud.model.db.tables.references.DEPLOYMENTS
import de.solidblocks.cloud.model.db.tables.references.ENVIRONMENTS
import de.solidblocks.cloud.model.db.tables.references.RESOURCE_GROUPS
import de.solidblocks.cloud.model.db.tables.references.SERVICES
import de.solidblocks.cloud.model.db.tables.references.TAKEOUTS
import de.solidblocks.cloud.model.db.tables.references.TENANTS
import de.solidblocks.cloud.model.entities.DeploymentId
import de.solidblocks.cloud.model.entities.DeploymentResourceId
import de.solidblocks.cloud.model.entities.ResourceEntityReference
import de.solidblocks.cloud.model.entities.ResourceGroupId
import de.solidblocks.cloud.model.entities.ResourceGroupName
import de.solidblocks.cloud.model.entities.ResourceGroupResourceId
import de.solidblocks.cloud.model.entities.ServiceId
import de.solidblocks.cloud.model.entities.ServiceName
import de.solidblocks.cloud.model.entities.ServiceResourceId
import de.solidblocks.cloud.model.entities.TakeoutId
import de.solidblocks.cloud.model.entities.TakeoutResourceId
import de.solidblocks.cloud.model.resourcegroups.ResourceGroupEntityReference
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.services.ServiceEntityReference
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
) : BaseRepository<TakeoutEntity, TakeoutId>(dsl) {
    /**
     * Records a takeout request in [TakeoutStatus.created].
     *
     * Throws when the deployment already has an unfinished takeout -
     * `idx_takeouts_deployment_pending` is what enforces that, so two racing requests
     * cannot both insert. Callers turn the violation into "here is the pending one".
     */
    @Transactional
    fun create(
        deployment: DeploymentId,
        permissions: ResourcePermissions,
    ): TakeoutEntity {
        val id = TakeoutId(newId())

        dsl
            .insertInto(
                TAKEOUTS,
                TAKEOUTS.ID,
                TAKEOUTS.RESOURCE_ID,
                TAKEOUTS.DEPLOYMENT,
                TAKEOUTS.STATUS,
                TAKEOUTS.CREATED,
            ).values(
                id.uuid,
                newResourceId(),
                deployment.uuid,
                TakeoutStatus.created.name,
                modelNow(),
            ).execute()

        return checkNotNull(get(id, permissions)) {
            "created takeout ${id.uuid} is not visible with the given permissions"
        }
    }

    /**
     * The one query; every accessor below narrows it with a filter.
     *
     * A takeout's data belongs to the deployment's *service*, so the tenant is resolved
     * on the service side. Its deployment hangs off an environment with a tenant of its
     * own, and both have to be covered for the takeout to be visible - the same rule the
     * deployment itself is read under (see DeploymentsRepository.list).
     */
    override fun list(
        permissions: ResourcePermissions,
        filter: Condition?,
        limit: Int?,
    ): List<TakeoutEntity> {
        val environmentTenants = TENANTS.`as`("environment_tenants")

        val joins =
            TAKEOUTS
                .join(DEPLOYMENTS)
                .on(TAKEOUTS.DEPLOYMENT.eq(DEPLOYMENTS.ID))
                .join(SERVICES)
                .on(DEPLOYMENTS.SERVICE.eq(SERVICES.ID))
                .join(RESOURCE_GROUPS)
                .on(SERVICES.RESOURCE_GROUP.eq(RESOURCE_GROUPS.ID))
                .join(TENANTS)
                .on(RESOURCE_GROUPS.TENANT.eq(TENANTS.ID))
                .join(ENVIRONMENTS)
                .on(DEPLOYMENTS.ENVIRONMENT.eq(ENVIRONMENTS.ID))
                .join(environmentTenants)
                .on(ENVIRONMENTS.TENANT.eq(environmentTenants.ID))

        return dsl
            .selectFrom(joins)
            .where(
                DSL
                    .noCondition()
                    .and(filter)
                    .and(
                        createPermissionConditions(
                            permissions.permissions,
                            tenants = TENANTS,
                            resourceGroups = RESOURCE_GROUPS,
                            environments = ENVIRONMENTS,
                            additionalTenants = listOf(environmentTenants),
                        ),
                    ),
            ).orderBy(TAKEOUTS.CREATED.desc())
            .apply { limit?.let { this.limit(it) } }
            .fetch()
            .map { it.toTakeoutEntity() }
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

    /** The deployment's unfinished takeout, if it has one; at most one by index. */
    fun pending(
        deployment: DeploymentId,
        permissions: ResourcePermissions,
    ) = list(
        permissions,
        TAKEOUTS.DEPLOYMENT.eq(deployment.uuid).and(TAKEOUTS.STATUS.`in`(TakeoutStatus.PENDING.map { it.name })),
    ).singleOrNull()

    /** Finished takeouts whose file is old enough to delete. */
    fun listExpirable(
        before: OffsetDateTime,
        permissions: ResourcePermissions,
    ) = list(
        permissions,
        TAKEOUTS.STATUS.eq(TakeoutStatus.finished.name).and(TAKEOUTS.FINISHED.lessThan(before)),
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
        TAKEOUTS.STATUS.eq(TakeoutStatus.running.name).and(TAKEOUTS.STARTED.lessThan(before)),
    )

    fun markRunning(id: TakeoutId) =
        transition(id, from = TakeoutStatus.created, to = TakeoutStatus.running) {
            it.set(TAKEOUTS.STARTED, modelNow())
        }

    fun markFinished(
        id: TakeoutId,
        path: String,
        sizeBytes: Long,
        sha256: String,
    ) = transition(id, from = TakeoutStatus.running, to = TakeoutStatus.finished) {
        it
            .set(TAKEOUTS.PATH, path)
            .set(TAKEOUTS.SIZE_BYTES, sizeBytes)
            .set(TAKEOUTS.SHA256, sha256)
            .set(TAKEOUTS.FINISHED, modelNow())
    }

    fun markFailed(
        id: TakeoutId,
        error: String,
    ) = transition(id, from = TakeoutStatus.running, to = TakeoutStatus.failed) {
        it
            .set(TAKEOUTS.ERROR, error.take(MAX_ERROR_LENGTH))
            .set(TAKEOUTS.FINISHED, modelNow())
    }

    /** Drops the file reference; the row stays as a record that the takeout existed. */
    fun markExpired(id: TakeoutId) =
        transition(id, from = TakeoutStatus.finished, to = TakeoutStatus.expired) {
            it.setNull(TAKEOUTS.PATH).setNull(TAKEOUTS.SIZE_BYTES).setNull(TAKEOUTS.SHA256)
        }

    /**
     * Compare-and-set: the update only applies while the row is still in [from], so a
     * second worker that raced past the same row changes nothing and gets false back.
     */
    private fun transition(
        id: TakeoutId,
        from: TakeoutStatus,
        to: TakeoutStatus,
        extra: (org.jooq.UpdateSetMoreStep<*>) -> org.jooq.UpdateSetMoreStep<*> = { it },
    ): Boolean =
        extra(
            dsl
                .update(TAKEOUTS)
                .set(TAKEOUTS.STATUS, to.name)
                .set(TAKEOUTS.UPDATED, modelNow()),
        ).where(TAKEOUTS.ID.eq(id.uuid).and(TAKEOUTS.STATUS.eq(from.name)))
            .execute() == 1

    companion object {
        private const val MAX_ERROR_LENGTH = 4096
    }
}

fun org.jooq.Record.toTakeoutEntity(): TakeoutEntity =
    TakeoutEntity(
        id = TakeoutId(get(TAKEOUTS.ID)!!),
        resourceId = TakeoutResourceId(get(TAKEOUTS.RESOURCE_ID)!!),
        deployment =
            ResourceEntityReference(
                DeploymentId(get(DEPLOYMENTS.ID)!!),
                DeploymentResourceId(get(DEPLOYMENTS.RESOURCE_ID)!!),
            ),
        service =
            ServiceEntityReference(
                ServiceId(get(SERVICES.ID)!!),
                ServiceResourceId(get(SERVICES.RESOURCE_ID)!!),
                ServiceName(get(SERVICES.NAME)!!),
                get(SERVICES.TYPE)!!,
                ResourceGroupEntityReference(
                    ResourceGroupId(get(RESOURCE_GROUPS.ID)!!),
                    ResourceGroupResourceId(get(RESOURCE_GROUPS.RESOURCE_ID)!!),
                    ResourceGroupName(get(RESOURCE_GROUPS.NAME)!!),
                    toTenantEntityReference(),
                ),
            ),
        status = TakeoutStatus.valueOf(get(TAKEOUTS.STATUS)!!),
        path = get(TAKEOUTS.PATH),
        sizeBytes = get(TAKEOUTS.SIZE_BYTES),
        sha256 = get(TAKEOUTS.SHA256),
        error = get(TAKEOUTS.ERROR),
        created = get(TAKEOUTS.CREATED)!!.toInstant(),
        started = get(TAKEOUTS.STARTED)?.toInstant(),
        finished = get(TAKEOUTS.FINISHED)?.toInstant(),
        updated = get(TAKEOUTS.UPDATED)?.toInstant(),
    )
