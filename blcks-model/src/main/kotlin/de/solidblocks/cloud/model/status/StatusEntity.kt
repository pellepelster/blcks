package de.solidblocks.cloud.model.status

import de.solidblocks.base.entities.Entity
import de.solidblocks.base.entities.StatusId
import java.time.Instant
import java.util.UUID

data class StatusEntity<S>(
    override val id: StatusId,
    val entity: UUID,
    val status: S,
    val timestamp: Instant,
) : Entity<StatusId> where S : Enum<S>, S : EntityStatusValue {
    override fun logText() = "status (${id.uuid})"
}

/** A status row as stored - the status is a plain name until it is resolved against an entity's enum. */
data class StatusEntityRaw(
    override val id: StatusId,
    val entity: UUID,
    val status: String,
    val timestamp: Instant,
) : Entity<StatusId> {
    override fun logText() = "status (${id.uuid})"
}
