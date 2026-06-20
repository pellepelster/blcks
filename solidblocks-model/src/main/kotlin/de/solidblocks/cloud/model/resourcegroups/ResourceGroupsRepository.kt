package de.solidblocks.cloud.model.resourcegroups

import de.solidblocks.cloud.model.BaseNamedRepository
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.ModelConstants.newResourceId
import de.solidblocks.cloud.model.db.tables.references.RESOURCE_GROUPS
import de.solidblocks.cloud.model.db.tables.references.TENANTS
import de.solidblocks.cloud.model.entities.EntityName
import de.solidblocks.cloud.model.entities.ResourceGroupId
import de.solidblocks.cloud.model.entities.ResourceGroupName
import de.solidblocks.cloud.model.entities.ResourceGroupResourceId
import de.solidblocks.cloud.model.entities.TenantId
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.tenants.TenantsRepository
import org.jooq.Condition
import org.jooq.DSLContext
import org.jooq.impl.DSL
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional

@Repository
class ResourceGroupsRepository(
    dsl: DSLContext,
    val tenantsRepository: TenantsRepository,
) : BaseNamedRepository<ResourceGroupEntity, ResourceGroupId, ResourceGroupName>(dsl) {
    override fun list(
        permissions: ResourcePermissions,
        filter: Condition?,
        limit: Int?,
        showDeleted: Boolean,
    ) = dsl
        .selectFrom(RESOURCE_GROUPS.leftJoin(TENANTS).on(RESOURCE_GROUPS.TENANT.eq(TENANTS.ID)))
        .where(
            if (showDeleted) {
                DSL.noCondition()
            } else {
                RESOURCE_GROUPS.DELETED.isNull
            }.and(filter).and(
                createPermissionConditions(
                    permissions.permissions,
                    tenants = TENANTS,
                    resourceGroups = RESOURCE_GROUPS,
                ),
            ),
        ).orderBy(RESOURCE_GROUPS.NAME.asc())
        .apply { limit?.let { this.limit(it) } }
        .fetch()
        .map {
            ResourceGroupEntity(
                id = ResourceGroupId(it.get(RESOURCE_GROUPS.ID)!!),
                resourceId = ResourceGroupResourceId(it.get(RESOURCE_GROUPS.RESOURCE_ID)!!),
                name = ResourceGroupName(it.get(RESOURCE_GROUPS.NAME)!!),
                tenant =
                    tenantsRepository.get(TenantId(it.get(RESOURCE_GROUPS.TENANT)!!), permissions)
                        ?: throw RuntimeException("no tenant found for resource group ${it.get(RESOURCE_GROUPS.ID)}"),
            )
        }

    @Transactional
    fun create(
        tenant: TenantId,
        name: String,
        permissions: ResourcePermissions,
    ): ResourceGroupEntity {
        EntityName.requireValid(name)

        val id = ResourceGroupId(newId())

        dsl
            .insertInto(RESOURCE_GROUPS)
            .columns(
                RESOURCE_GROUPS.ID,
                RESOURCE_GROUPS.RESOURCE_ID,
                RESOURCE_GROUPS.NAME,
                RESOURCE_GROUPS.CREATED,
                RESOURCE_GROUPS.TENANT,
            ).values(id.uuid, newResourceId(), name, modelNow(), tenant.uuid)
            .execute()

        return get(id, permissions)!!
    }

    override fun get(
        id: ResourceGroupId,
        permissions: ResourcePermissions,
    ) = list(permissions, RESOURCE_GROUPS.ID.eq(id.uuid)).singleOrNull()

    override fun get(
        name: ResourceGroupName,
        permissions: ResourcePermissions,
        showDeleted: Boolean,
    ) = list(permissions, RESOURCE_GROUPS.NAME.eq(name.name), showDeleted = showDeleted).singleByName(name)

    fun get(
        tenant: TenantId,
        name: ResourceGroupName,
        permissions: ResourcePermissions,
    ) = list(
        permissions,
        RESOURCE_GROUPS.TENANT.eq(tenant.uuid).and(RESOURCE_GROUPS.NAME.eq(name.name)),
    ).singleOrNull()

    fun list(
        tenant: TenantId,
        permissions: ResourcePermissions,
    ) = list(permissions, RESOURCE_GROUPS.TENANT.eq(tenant.uuid))
}
