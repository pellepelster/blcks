package de.solidblocks.model.status

import de.solidblocks.model.entities.Entity
import de.solidblocks.model.entities.HealthId
import java.time.Instant
import java.util.UUID

data class HealthEntity(
    override val id: HealthId,
    val entity: UUID,
    val status: EntityHealthStatus,
    val timestamp: Instant,
) : Entity<HealthId>
