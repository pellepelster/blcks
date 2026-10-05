package de.solidblocks.cloud.model

import de.solidblocks.base.entities.Entity
import de.solidblocks.base.entities.EntityId
import de.solidblocks.base.entities.EntityName
import de.solidblocks.cloud.model.db.tables.Environments
import de.solidblocks.cloud.model.db.tables.ResourceGroups
import de.solidblocks.cloud.model.db.tables.Tenants
import de.solidblocks.cloud.model.resources.ResourcePermission
import org.jooq.Condition
import org.jooq.DSLContext
import org.jooq.impl.DSL

abstract class BaseRepository<T : Entity<ID>, ID : EntityId>(
    val dsl: DSLContext,
) : Repository<T, ID> {
    protected fun <X> List<X>.singleByName(name: EntityName): X? =
        when (size) {
            0 -> null
            1 -> first()
            else ->
                throw IllegalStateException(
                    "lookup by name '${name.name}' is ambiguous: $size matches; scope the lookup by its parent",
                )
        }

    protected fun <T> pageOf(
        page: Int,
        pageSize: Int,
        count: () -> Int,
        window: (limit: Int, offset: Int) -> List<T>,
    ): Page<T> = Page(window(pageSize, page * pageSize), count().toLong(), page, pageSize)

    companion object {
        fun createPermissionConditions(
            permissions: List<ResourcePermission>,
            tenants: Tenants,
            resourceGroups: ResourceGroups? = null,
            environments: Environments? = null,
        ): Condition {
            if (permissions.isEmpty()) {
                return DSL.falseCondition()
            }

            var conditions: Condition = DSL.noCondition()

            for (permission in permissions) {
                var condition: Condition = DSL.trueCondition()

                if (!permission.tenant.wildcard && permission.tenant.tenant != null) {
                    condition = condition.and(tenants.NAME.eq(permission.tenant.tenant))
                }

                if (resourceGroups != null && !permission.resourceGroup.wildcard && permission.resourceGroup.resourceGroup != null) {
                    condition = condition.and(resourceGroups.NAME.eq(permission.resourceGroup.resourceGroup))
                }

                if (environments != null && !permission.environment.wildcard && permission.environment.environment != null) {
                    condition = condition.and(environments.NAME.eq(permission.environment.environment))
                }

                conditions = conditions.or(condition)
            }

            return conditions
        }
    }
}
