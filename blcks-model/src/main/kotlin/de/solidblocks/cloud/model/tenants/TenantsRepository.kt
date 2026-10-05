package de.solidblocks.cloud.model.tenants

import de.solidblocks.base.entities.EntityName
import de.solidblocks.base.entities.LogsAccountId
import de.solidblocks.base.entities.ResourceGroupId
import de.solidblocks.base.entities.ResourceGroupName
import de.solidblocks.base.entities.ResourceGroupResourceId
import de.solidblocks.base.entities.TenantId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.base.entities.TenantResourceId
import de.solidblocks.cloud.model.BaseNamedRepository
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.ModelConstants.newResourceId
import de.solidblocks.cloud.model.Page
import de.solidblocks.cloud.model.db.tables.references.ENVIRONMENTS
import de.solidblocks.cloud.model.db.tables.references.RESOURCE_GROUPS
import de.solidblocks.cloud.model.db.tables.references.TENANTS
import de.solidblocks.cloud.model.environments.EnvironmentsRepository
import de.solidblocks.cloud.model.environments.toEnvironmentEntityReference
import de.solidblocks.cloud.model.references.ResourceGroupEntityReference
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.status.EntityHealthRepository
import de.solidblocks.cloud.model.status.EntityStatusRepository
import org.jooq.Condition
import org.jooq.DSLContext
import org.jooq.impl.DSL
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional

@Repository
class TenantsRepository(
    dsl: DSLContext,
    val entityHealthRepository: EntityHealthRepository,
    val entityStatusRepository: EntityStatusRepository,
) : BaseNamedRepository<TenantEntity, TenantId, TenantName>(dsl) {
    @Transactional
    fun create(
        name: String,
        permissions: ResourcePermissions,
        resourceId: TenantResourceId = TenantResourceId(newResourceId()),
    ): TenantEntity {
        EntityName.requireValid(name)

        val id = TenantId(newId())

        dsl
            .insertInto(TENANTS)
            .columns(
                TENANTS.ID,
                TENANTS.RESOURCE_ID,
                TENANTS.NAME,
                TENANTS.CREATED,
            ).values(id.uuid, resourceId.id, name, modelNow())
            .execute()

        return checkNotNull(get(id, permissions)) {
            "created tenant ${id.uuid} is not visible with the given permissions"
        }
    }

    private fun joins() =
        TENANTS
            .leftJoin(entityHealthRepository.latestPerEntity(TENANTS.ID))
            .on(DSL.trueCondition())
            .leftJoin(entityStatusRepository.latestPerEntity(TENANTS.ID))
            .on(DSL.trueCondition())

    private fun where(
        permissions: ResourcePermissions,
        filter: Condition?,
    ) = DSL
        .noCondition()
        .and(filter)
        .and(createPermissionConditions(permissions.permissions, tenants = TENANTS))

    fun page(
        permissions: ResourcePermissions,
        filter: Condition?,
        page: Int,
        pageSize: Int,
    ): Page<TenantEntity> {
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
                    .toTenantEntities(permissions)
            },
        )
    }

    override fun list(
        permissions: ResourcePermissions,
        filter: Condition?,
        limit: Int?,
    ) = dsl
        .selectFrom(joins())
        .where(where(permissions, filter))
        .orderBy(ORDER)
        .apply { limit?.let { this.limit(it) } }
        .fetch()
        .toTenantEntities(permissions)

    private fun org.jooq.Result<out org.jooq.Record>.toTenantEntities(permissions: ResourcePermissions) =
        map {
            val tenant = it.get(TENANTS.ID)!!
            TenantEntity(
                id = TenantId(tenant),
                name = TenantName(it.get(TENANTS.NAME)!!),
                resourceId = TenantResourceId(it.get(TENANTS.RESOURCE_ID)!!),
                logsAccountId = LogsAccountId(it.get(TENANTS.LOGS_ACCOUNT_ID)!!),
                resourceGroups = emptyList(),
                health = entityHealthRepository.toHealthOrDefault(it, tenant),
                status = entityStatusRepository.toStatusOrDefault(it, tenant, TenantStatus.unknown),
                environments = emptyList(),
                deletionRequested = it.get(TENANTS.DELETION_REQUESTED)?.toInstant(),
                deleted = it.get(TENANTS.DELETED)?.toInstant(),
            )
        }.let { attachBreadcrumbs(it, permissions) }

    private fun attachBreadcrumbs(
        tenants: List<TenantEntity>,
        permissions: ResourcePermissions,
    ): List<TenantEntity> {
        if (tenants.isEmpty()) {
            return tenants
        }

        val ids = tenants.map { it.id.uuid }

        val resourceGroupsByTenant =
            dsl
                .selectFrom(RESOURCE_GROUPS.leftJoin(TENANTS).on(RESOURCE_GROUPS.TENANT.eq(TENANTS.ID)))
                .where(
                    RESOURCE_GROUPS.TENANT
                        .`in`(ids)
                        .and(
                            createPermissionConditions(
                                permissions.permissions,
                                tenants = TENANTS,
                                resourceGroups = RESOURCE_GROUPS,
                            ),
                        ),
                ).orderBy(RESOURCE_GROUPS.NAME.asc())
                .fetch()
                .groupBy({ it.get(RESOURCE_GROUPS.TENANT)!! }) {
                    ResourceGroupEntityReference(
                        ResourceGroupId(it.get(RESOURCE_GROUPS.ID)!!),
                        ResourceGroupResourceId(it.get(RESOURCE_GROUPS.RESOURCE_ID)!!),
                        ResourceGroupName(it.get(RESOURCE_GROUPS.NAME)!!),
                        it.toTenantEntityReference(),
                    )
                }

        val environmentsByTenant =
            dsl
                .selectFrom(ENVIRONMENTS.leftJoin(TENANTS).on(ENVIRONMENTS.TENANT.eq(TENANTS.ID)))
                .where(
                    ENVIRONMENTS.TENANT
                        .`in`(ids)
                        .and(EnvironmentsRepository.ACTIVE)
                        .and(
                            createPermissionConditions(
                                permissions.permissions,
                                tenants = TENANTS,
                                environments = ENVIRONMENTS,
                            ),
                        ),
                ).orderBy(ENVIRONMENTS.NAME.asc())
                .fetch()
                .groupBy({ it.get(ENVIRONMENTS.TENANT)!! }) {
                    it.toEnvironmentEntityReference()
                }

        return tenants.map {
            it.copy(
                resourceGroups = resourceGroupsByTenant[it.id.uuid] ?: emptyList(),
                environments = environmentsByTenant[it.id.uuid] ?: emptyList(),
            )
        }
    }

    override fun get(
        name: TenantName,
        permissions: ResourcePermissions,
    ) = list(permissions, TENANTS.NAME.eq(name.name)).singleOrNull()

    override fun get(
        id: TenantId,
        permissions: ResourcePermissions,
    ) = list(permissions, TENANTS.ID.eq(id.uuid)).singleOrNull()

    @Transactional
    fun requestDeletion(
        id: TenantId,
        permissions: ResourcePermissions,
    ): TenantDeletionResult {
        get(id, permissions) ?: return TenantDeletionResult.NotFound

        val row =
            dsl
                .selectFrom(TENANTS)
                .where(TENANTS.ID.eq(id.uuid))
                .forUpdate()
                .fetchOne() ?: return TenantDeletionResult.NotFound

        if (row.deleted != null) return TenantDeletionResult.NotActive
        if (row.deletionRequested != null) return TenantDeletionResult.AlreadyRequested

        val now = modelNow()
        dsl
            .update(TENANTS)
            .set(TENANTS.DELETION_REQUESTED, now)
            .set(TENANTS.UPDATED, now)
            .where(TENANTS.ID.eq(id.uuid))
            .execute()

        return TenantDeletionResult.Requested
    }

    fun markDeleted(id: TenantId): Boolean {
        val now = modelNow()
        return dsl
            .update(TENANTS)
            .set(TENANTS.DELETED, now)
            .set(TENANTS.UPDATED, now)
            .where(TENANTS.ID.eq(id.uuid))
            .and(TENANTS.DELETION_REQUESTED.isNotNull)
            .and(TENANTS.DELETED.isNull)
            .execute() == 1
    }

    fun listPendingDeletion(permissions: ResourcePermissions) = list(permissions, PENDING_DELETION)

    fun listActive(permissions: ResourcePermissions) = list(permissions, TENANTS.DELETION_REQUESTED.isNull)

    companion object {
        val PENDING_DELETION: Condition = TENANTS.DELETION_REQUESTED.isNotNull.and(TENANTS.DELETED.isNull)

        private val ORDER = listOf(TENANTS.NAME.asc(), TENANTS.ID.asc())
    }
}
