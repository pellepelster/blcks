package de.solidblocks.cloud.model

import de.solidblocks.base.entities.Entity
import de.solidblocks.base.entities.EntityId
import de.solidblocks.base.entities.EntityName
import org.jooq.DSLContext

abstract class BaseNamedRepository<T : Entity<ID>, ID : EntityId, NAME : EntityName>(
    dsl: DSLContext,
) : BaseRepository<T, ID>(dsl),
    NamedRepository<T, ID, NAME>
