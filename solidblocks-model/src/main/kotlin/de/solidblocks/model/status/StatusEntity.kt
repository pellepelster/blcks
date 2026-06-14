package de.solidblocks.model.status

import de.solidblocks.model.entities.Entity
import de.solidblocks.model.entities.StatusId
import java.time.Instant

data class StatusEntity(
    override val id: StatusId,
    val status: EntityStatus,
    val timestamp: Instant,
) : Entity<StatusId>
