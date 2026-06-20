package de.solidblocks.cloud.model

import de.solidblocks.cloud.model.entities.Entity
import de.solidblocks.cloud.model.entities.EntityId
import de.solidblocks.cloud.model.resources.ResourcePermissions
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
