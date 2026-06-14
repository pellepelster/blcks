package de.solidblocks.model

import de.solidblocks.model.entities.Entity
import de.solidblocks.model.entities.EntityId
import de.solidblocks.model.entities.EntityName
import de.solidblocks.model.resources.ResourcePermissions
import org.jooq.DSLContext

abstract class BaseNamedRepository<T : Entity<ID>, ID : EntityId, NAME : EntityName>(
    dsl: DSLContext,
) : BaseRepository<T, ID>(dsl),
    NamedRepository<T, ID, NAME> {
    fun exists(
        name: NAME,
        permissions: ResourcePermissions,
        showDeleted: Boolean = false,
    ) = get(name, permissions, showDeleted) != null
}
