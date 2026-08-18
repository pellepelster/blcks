package de.solidblocks.cloud.model

import de.solidblocks.cloud.model.entities.Entity
import de.solidblocks.cloud.model.entities.EntityId
import de.solidblocks.cloud.model.entities.EntityName
import org.jooq.DSLContext

abstract class BaseNamedRepository<T : Entity<ID>, ID : EntityId, NAME : EntityName>(
    dsl: DSLContext,
) : BaseRepository<T, ID>(dsl),
    NamedRepository<T, ID, NAME>
