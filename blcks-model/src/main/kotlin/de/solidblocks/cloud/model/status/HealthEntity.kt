package de.solidblocks.cloud.model.status

import de.solidblocks.base.entities.Entity
import de.solidblocks.base.entities.HealthId
import de.solidblocks.cloud.api.health.HealthStatus
import java.time.Instant
import java.util.UUID

data class HealthEntity(
    override val id: HealthId,
    val entity: UUID,
    val status: HealthStatus,
    val timestamp: Instant,
) : Entity<HealthId> {
    override fun logText() = "health (${id.uuid})"
}
