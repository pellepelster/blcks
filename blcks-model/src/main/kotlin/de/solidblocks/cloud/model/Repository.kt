package de.solidblocks.cloud.model

import de.solidblocks.base.entities.Entity
import de.solidblocks.base.entities.EntityId
import de.solidblocks.cloud.model.resources.ResourcePermissions
import org.jooq.Condition

interface Repository<T : Entity<ID>, ID : EntityId> {
    fun list(
        permissions: ResourcePermissions,
        filter: Condition? = null,
        limit: Int? = null,
    ): List<T>

    fun get(
        id: ID,
        permissions: ResourcePermissions,
    ): T?
}
