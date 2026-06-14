package de.solidblocks.model

import de.solidblocks.model.entities.Entity
import de.solidblocks.model.entities.EntityId
import de.solidblocks.model.entities.EntityName
import de.solidblocks.model.resources.ResourcePermissions

interface NamedRepository<T : Entity<ID>, ID : EntityId, NAME : EntityName> : Repository<T, ID> {
    fun get(
        name: NAME,
        permissions: ResourcePermissions,
        showDeleted: Boolean = false,
    ): T?
}
