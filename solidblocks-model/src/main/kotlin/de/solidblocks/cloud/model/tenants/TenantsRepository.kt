package de.solidblocks.cloud.model.tenants

import de.solidblocks.cloud.model.BaseNamedRepository
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.ModelConstants.newResourceId
import de.solidblocks.cloud.model.db.tables.references.ENVIRONMENTS
import de.solidblocks.cloud.model.db.tables.references.RESOURCE_GROUPS
import de.solidblocks.cloud.model.db.tables.references.TENANTS
import de.solidblocks.cloud.model.entities.EntityName
import de.solidblocks.cloud.model.entities.EnvironmentId
import de.solidblocks.cloud.model.entities.EnvironmentName
import de.solidblocks.cloud.model.entities.EnvironmentResourceId
import de.solidblocks.cloud.model.entities.NamedResourceEntityBreadcrumb
import de.solidblocks.cloud.model.entities.ResourceGroupId
import de.solidblocks.cloud.model.entities.ResourceGroupName
import de.solidblocks.cloud.model.entities.ResourceGroupResourceId
import de.solidblocks.cloud.model.entities.TenantId
import de.solidblocks.cloud.model.entities.TenantName
import de.solidblocks.cloud.model.entities.TenantResourceId
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.status.EntityHealthRepository
import org.jooq.Condition
import org.jooq.DSLContext
import org.jooq.impl.DSL
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional

@Repository
class TenantsRepository(
    dsl: DSLContext,
    val entityHealthRepository: EntityHealthRepository,
) : BaseNamedRepository<TenantEntity, TenantId, TenantName>(dsl) {
    @Transactional
    fun create(
        name: String,
        permissions: ResourcePermissions,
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
            ).values(id.uuid, newResourceId(), name, modelNow())
            .execute()

        return get(id, permissions)!!
    }

    override fun list(
        permissions: ResourcePermissions,
        filter: Condition?,
        limit: Int?,
        showDeleted: Boolean,
    ) = dsl
        .selectFrom(TENANTS)
        .where(
            if (showDeleted) {
                DSL.noCondition()
            } else {
                TENANTS.DELETED.isNull
            }.and(filter).and(createPermissionConditions(permissions.permissions, tenants = TENANTS)),
        ).orderBy(TENANTS.NAME.asc())
        .apply { limit?.let { this.limit(it) } }
        .fetch()
        .map {
            TenantEntity(
                id = TenantId(it.get(TENANTS.ID)!!),
                name = TenantName(it.get(TENANTS.NAME)!!),
                resourceId = TenantResourceId(it.get(TENANTS.RESOURCE_ID)!!),
                resourceGroups =
                    dsl
                        .selectFrom(RESOURCE_GROUPS)
                        .where(RESOURCE_GROUPS.TENANT.eq(it.get(TENANTS.ID)))
                        .fetch()
                        .map { resourceGroup ->
                            NamedResourceEntityBreadcrumb(
                                ResourceGroupId(resourceGroup.id!!),
                                ResourceGroupResourceId(resourceGroup.resourceId!!),
                                ResourceGroupName(resourceGroup.name!!),
                            )
                        },
                health = entityHealthRepository.latestWithDefault(it.get(TENANTS.ID)!!),
                environments =
                    dsl
                        .selectFrom(ENVIRONMENTS)
                        .where(ENVIRONMENTS.TENANT.eq(it.get(TENANTS.ID)))
                        .fetch()
                        .map { environment ->
                            NamedResourceEntityBreadcrumb(
                                EnvironmentId(environment.id!!),
                                EnvironmentResourceId(environment.resourceId!!),
                                EnvironmentName(environment.name!!),
                            )
                        },
            )
        }

    override fun get(
        name: TenantName,
        permissions: ResourcePermissions,
        showDeleted: Boolean,
        // Tenant names are globally unique (idx_tenants_name), so singleOrNull never sees ambiguity
        // and the parent-scoped singleByName used by the other named repositories does not apply.
    ) = list(permissions, TENANTS.NAME.eq(name.name), showDeleted = showDeleted).singleOrNull()

    override fun get(
        id: TenantId,
        permissions: ResourcePermissions,
    ) = list(permissions, TENANTS.ID.eq(id.uuid)).singleOrNull()
}
