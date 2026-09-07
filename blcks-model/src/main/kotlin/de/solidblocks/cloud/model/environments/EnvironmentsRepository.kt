package de.solidblocks.cloud.model.environments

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
     * Records that a tenant asked for the environment to be deleted; the reconcile loop does the
     * rest and sets `deleted` when it is done. Refused while the environment still holds a machine
     * or a deployed service: both would go with the environment, so each is deleted first - a
     * deployment before its machine, a machine before its environment.
     *
     * The environment row is taken `FOR UPDATE` and held until commit. That is what a server or a
     * deployment arriving in this environment waits on: both reference it, and such an insert
     * holds its target `FOR KEY SHARE`, which only `FOR UPDATE` conflicts with. So neither can
     * land between the checks and the write.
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
     * Records that the destroy went through: everything the environment held is gone and the row
     * is history from here on. Only an environment whose deletion was requested and is not yet
     * marked deleted takes it, so a second run of the destroy job moves nothing. Returns whether
     * the row was marked.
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

    companion object {
        /** An environment that still holds its resources: not deleted. One merely requested is still active. */
        val ACTIVE: Condition = ENVIRONMENTS.DELETED.isNull
    }

    @Transactional
    fun create(
        tenant: TenantId,
        name: String,
        publicDefault: Boolean,
        permissions: ResourcePermissions,
    ): EnvironmentEntity {
        EntityName.requireValid(name)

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

        return checkNotNull(get(id, permissions)) {
            "created environment ${id.uuid} is not visible with the given permissions"
        }
    }

    override fun get(
        id: EnvironmentId,
        permissions: ResourcePermissions,
    ): EnvironmentEntity? = list(permissions, ENVIRONMENTS.ID.eq(id.uuid)).singleOrNull()

    override fun get(
        name: EnvironmentName,
        permissions: ResourcePermissions,
    ): EnvironmentEntity? = list(permissions, ENVIRONMENTS.NAME.eq(name.name)).singleByName(name)

    fun list(
        tenant: TenantId,
        permissions: ResourcePermissions,
    ) = list(permissions, ENVIRONMENTS.TENANT.eq(tenant.uuid))

    fun get(
        tenant: TenantId,
        name: EnvironmentName,
        permissions: ResourcePermissions,
    ) = list(permissions, ENVIRONMENTS.NAME.eq(name.name).and(ENVIRONMENTS.TENANT.eq(tenant.uuid))).singleOrNull()

    fun get(
        resourceId: EnvironmentResourceId,
        permissions: ResourcePermissions,
    ) = list(permissions, ENVIRONMENTS.RESOURCE_ID.eq(resourceId.id)).singleOrNull()
}
