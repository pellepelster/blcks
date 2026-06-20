package de.solidblocks.cloud.model

import de.solidblocks.cloud.model.entities.Entity
import de.solidblocks.cloud.model.entities.EntityId
import de.solidblocks.cloud.model.entities.EntityName
import de.solidblocks.cloud.model.resources.ResourcePermissions

interface NamedRepository<T : Entity<ID>, ID : EntityId, NAME : EntityName> : Repository<T, ID> {
    fun get(
        name: NAME,
        permissions: ResourcePermissions,
        showDeleted: Boolean = false,
    ): T?
}
