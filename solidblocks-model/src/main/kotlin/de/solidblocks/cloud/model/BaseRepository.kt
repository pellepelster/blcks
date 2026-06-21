package de.solidblocks.cloud.model

import de.solidblocks.cloud.model.db.tables.Environments
import de.solidblocks.cloud.model.db.tables.ResourceGroups
import de.solidblocks.cloud.model.db.tables.Tenants
import de.solidblocks.cloud.model.entities.Entity
import de.solidblocks.cloud.model.entities.EntityId
import de.solidblocks.cloud.model.entities.EntityName
import de.solidblocks.cloud.model.resources.ResourcePermission
import de.solidblocks.cloud.model.resources.ResourcePermissions
import org.jooq.Condition
import org.jooq.DSLContext
import org.jooq.Field
import org.jooq.impl.DSL
import java.time.LocalDateTime

abstract class BaseRepository<T : Entity<ID>, ID : EntityId>(
    val dsl: DSLContext,
) : Repository<T, ID> {
    fun exists(
        id: ID,
        permissions: ResourcePermissions,
    ) = get(id, permissions) != null

    /**
     * Resolves a name-based lookup whose name column is only unique within a parent scope. Returns
     * the single match or null, but throws a descriptive error on ambiguity instead of the cryptic
     * [kotlin.collections.singleOrNull] failure, so callers know to scope the lookup by parent.
     */
    protected fun <X> List<X>.singleByName(name: EntityName): X? =
        when (size) {
            0 -> null
            1 -> first()
            else ->
                throw IllegalStateException(
                    "lookup by name '${name.name}' is ambiguous: $size matches; scope the lookup by its parent",
                )
        }

    /** Soft-delete filter: matches every row when [showDeleted], otherwise only rows where [deleted] is null. */
    protected fun notDeleted(
        deleted: Field<LocalDateTime?>,
        showDeleted: Boolean,
    ): Condition = if (showDeleted) DSL.noCondition() else deleted.isNull

    companion object {
        fun createPermissionConditions(
            permissions: List<ResourcePermission>,
            tenants: Tenants,
            resourceGroups: ResourceGroups? = null,
            environments: Environments? = null,
        ): Condition {
            // Deny by default: an empty permission set grants no visibility.
            if (permissions.isEmpty()) {
                return DSL.falseCondition()
            }

            var conditions: Condition = DSL.noCondition()

            for (permission in permissions) {
                // Start from trueCondition so a permission that constrains nothing in scope (e.g. a
                // full wildcard) grants everything. A noCondition() start would be silently dropped
                // by the surrounding .or(), under-granting a match-all permission combined with a
                // narrower one.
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
