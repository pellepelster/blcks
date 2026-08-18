package de.solidblocks.cloud.model.status

import de.solidblocks.cloud.model.entities.Entity
import de.solidblocks.cloud.model.entities.StatusId
import java.time.Instant
import java.util.UUID

data class StatusEntity<S>(
    override val id: StatusId,
    val entity: UUID,
    val status: S,
    val timestamp: Instant,
) : Entity<StatusId> where S : Enum<S>, S : EntityStatusValue

/** A status row as stored - the status is a plain name until it is resolved against an entity's enum. */
data class StatusEntityRaw(
    override val id: StatusId,
    val entity: UUID,
    val status: String,
    val timestamp: Instant,
) : Entity<StatusId>
