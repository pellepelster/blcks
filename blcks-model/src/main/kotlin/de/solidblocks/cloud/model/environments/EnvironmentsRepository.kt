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

    fun activeServerNames(id: EnvironmentId): List<String> =
        dsl
            .select(SERVERS.NAME)
            .from(SERVERS)
            .where(SERVERS.ENVIRONMENT.eq(id.uuid).and(ServersRepository.ACTIVE))
            .orderBy(SERVERS.NAME)
            .fetch(SERVERS.NAME)
            .filterNotNull()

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
        val ACTIVE: Condition = ENVIRONMENTS.DELETED.isNull
    }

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

    override fun get(
        name: EnvironmentName,
        permissions: ResourcePermissions,
    ): EnvironmentEntity? = list(permissions, ENVIRONMENTS.NAME.eq(name.name).and(ACTIVE)).singleByName(name)

    fun list(
        tenant: TenantId,
        permissions: ResourcePermissions,
    ) = list(permissions, ENVIRONMENTS.TENANT.eq(tenant.uuid).and(ACTIVE))

    fun listActive(permissions: ResourcePermissions) = list(permissions, ACTIVE)

    fun list(
        ids: Collection<EnvironmentId>,
        permissions: ResourcePermissions,
    ): List<EnvironmentEntity> = if (ids.isEmpty()) emptyList() else list(permissions, ENVIRONMENTS.ID.`in`(ids.map { it.uuid }))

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
