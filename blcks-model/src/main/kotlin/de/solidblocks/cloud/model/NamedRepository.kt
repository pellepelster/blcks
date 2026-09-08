package de.solidblocks.cloud.model

import de.solidblocks.base.entities.Entity
import de.solidblocks.base.entities.EntityId
import de.solidblocks.base.entities.EntityName
import de.solidblocks.cloud.model.resources.ResourcePermissions

interface NamedRepository<T : Entity<ID>, ID : EntityId, NAME : EntityName> : Repository<T, ID> {
    fun get(
        name: NAME,
        permissions: ResourcePermissions,
    ): T?
}
