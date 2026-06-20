package de.solidblocks.cloud.model.status

import de.solidblocks.cloud.model.entities.Entity
import de.solidblocks.cloud.model.entities.StatusId
import java.time.Instant

data class StatusEntity(
    override val id: StatusId,
    val status: EntityStatus,
    val timestamp: Instant,
) : Entity<StatusId>
