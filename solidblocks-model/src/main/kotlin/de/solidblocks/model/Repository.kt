package de.solidblocks.model

import de.solidblocks.model.entities.Entity
import de.solidblocks.model.entities.EntityId
import de.solidblocks.model.resources.ResourcePermissions
import org.jooq.Condition

interface Repository<T : Entity<ID>, ID : EntityId> {
    fun list(
        permissions: ResourcePermissions,
        filter: Condition? = null,
        limit: Int? = null,
        showDeleted: Boolean = false,
    ): List<T>

    fun get(
        id: ID,
        permissions: ResourcePermissions,
    ): T?
}
