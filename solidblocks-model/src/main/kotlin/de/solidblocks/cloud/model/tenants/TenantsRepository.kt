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
import de.solidblocks.cloud.model.entities.NamedResourceEntityReference
import de.solidblocks.cloud.model.entities.ResourceGroupId
import de.solidblocks.cloud.model.entities.ResourceGroupName
import de.solidblocks.cloud.model.entities.ResourceGroupResourceId
import de.solidblocks.cloud.model.entities.TenantId
import de.solidblocks.cloud.model.entities.TenantName
import de.solidblocks.cloud.model.entities.TenantResourceId
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.status.EntityHealthRepository
import de.solidblocks.cloud.model.status.EntityStatusRepository
import org.jooq.Condition
import org.jooq.DSLContext
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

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
        .selectFrom(
            TENANTS
                .leftJoin(entityHealthRepository.latestHealth)
                .on(TENANTS.ID.eq(entityHealthRepository.latestHealthEntity()))
                .leftJoin(entityStatusRepository.latestStatus)
                .on(TENANTS.ID.eq(entityStatusRepository.latestStatusEntity())),
        ).where(
            notDeleted(TENANTS.DELETED, showDeleted)
                .and(filter)
                .and(createPermissionConditions(permissions.permissions, tenants = TENANTS)),
        ).orderBy(TENANTS.NAME.asc())
        .apply { limit?.let { this.limit(it) } }
        .fetch()
        .map {
            val tenant = it.get(TENANTS.ID)!!
            TenantEntity(
                id = TenantId(tenant),
                name = TenantName(it.get(TENANTS.NAME)!!),
                resourceId = TenantResourceId(it.get(TENANTS.RESOURCE_ID)!!),
                resourceGroups = resourceGroupBreadcrumbs(tenant),
                health = entityHealthRepository.toHealthOrDefault(it, tenant),
                status = entityStatusRepository.toStatusOrDefault(it, tenant),
                environments = environmentBreadcrumbs(tenant),
            )
        }

    private fun resourceGroupBreadcrumbs(tenant: UUID) =
        dsl
            .selectFrom(RESOURCE_GROUPS)
            .where(RESOURCE_GROUPS.TENANT.eq(tenant))
            .fetch()
            .map {
                NamedResourceEntityReference(
                    ResourceGroupId(it.id!!),
                    ResourceGroupResourceId(it.resourceId!!),
                    ResourceGroupName(it.name!!),
                )
            }

    private fun environmentBreadcrumbs(tenant: UUID) =
        dsl
            .selectFrom(ENVIRONMENTS)
            .where(ENVIRONMENTS.TENANT.eq(tenant))
            .fetch()
            .map {
                NamedResourceEntityReference(
                    EnvironmentId(it.id!!),
                    EnvironmentResourceId(it.resourceId!!),
                    EnvironmentName(it.name!!),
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
