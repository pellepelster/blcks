package de.solidblocks.cloud.model.status

import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.model.entities.Entity
import de.solidblocks.cloud.model.entities.HealthId
import java.time.Instant
import java.util.UUID

data class HealthEntity(
    override val id: HealthId,
    val entity: UUID,
    val status: HealthStatus,
    val timestamp: Instant,
) : Entity<HealthId>
