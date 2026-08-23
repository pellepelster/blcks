package de.solidblocks.cloud.model.tenants

import de.solidblocks.base.entities.EntityName
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.EnvironmentName
import de.solidblocks.base.entities.EnvironmentResourceId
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
import de.solidblocks.cloud.model.db.tables.references.ENVIRONMENTS
import de.solidblocks.cloud.model.db.tables.references.RESOURCE_GROUPS
import de.solidblocks.cloud.model.db.tables.references.TENANTS
import de.solidblocks.cloud.model.references.EnvironmentEntityReference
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

    override fun list(
        permissions: ResourcePermissions,
        filter: Condition?,
        limit: Int?,
    ) = dsl
        .selectFrom(
            TENANTS
                .leftJoin(entityHealthRepository.latestPerEntity)
                .on(TENANTS.ID.eq(entityHealthRepository.latestPerEntityKey()))
                .leftJoin(entityStatusRepository.latestPerEntity)
                .on(TENANTS.ID.eq(entityStatusRepository.latestPerEntityKey())),
        ).where(
            DSL
                .noCondition()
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
                resourceGroups = emptyList(),
                health = entityHealthRepository.toHealthOrDefault(it, tenant),
                status = entityStatusRepository.toStatusOrDefault(it, tenant, TenantStatus.unknown),
                environments = emptyList(),
            )
        }.let { attachBreadcrumbs(it, permissions) }

    /**
     * Attaches each tenant's resource-group and environment breadcrumbs in batched queries (no N+1).
     * The breadcrumb queries apply the same permission conditions as the resource-group and
     * environment repositories, so they never reveal rows those repositories would filter out.
     */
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
                    EnvironmentEntityReference(
                        EnvironmentId(it.get(ENVIRONMENTS.ID)!!),
                        EnvironmentResourceId(it.get(ENVIRONMENTS.RESOURCE_ID)!!),
                        EnvironmentName(it.get(ENVIRONMENTS.NAME)!!),
                        it.toTenantEntityReference(),
                    )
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
        // Tenant names are globally unique (idx_tenants_name), so singleOrNull never sees ambiguity
        // and the parent-scoped singleByName used by the other named repositories does not apply.
    ) = list(permissions, TENANTS.NAME.eq(name.name)).singleOrNull()

    override fun get(
        id: TenantId,
        permissions: ResourcePermissions,
    ) = list(permissions, TENANTS.ID.eq(id.uuid)).singleOrNull()
}
