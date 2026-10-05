package de.solidblocks.cloud.backend.health

import de.solidblocks.base.entities.Entity
import de.solidblocks.base.entities.EntityId
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.status.EntityHealthRepository
import de.solidblocks.cloud.model.status.HealthEntity
import org.springframework.stereotype.Component
import java.util.UUID

@Component
class EntityHealthService(
    val repository: EntityHealthRepository,
    private val activityLogService: ActivityLogService,
) {
    fun latest(id: EntityId) = latest(id.uuid)

    fun latest(entity: Entity<*>) = latest(entity.id)

    fun latest(id: UUID) = repository.latest(id)

    fun latest(ids: Collection<EntityId>): Map<UUID, HealthEntity> = repository.latest(ids.map { it.uuid })

    fun wasEverHealthy(id: EntityId) = repository.wasEverHealthy(id)

    fun updateStatus(
        id: EntityId,
        status: HealthStatus,
    ) = repository.updateStatus(id, status)

    fun updateStatus(
        entity: Entity<*>,
        health: HealthStatus,
    ) {
        val previous = latest(entity)?.status
        repository.updateStatus(entity.id, health)

        if (previous == null || previous == health) {
            return
        }

        activityLogService.log(
            entity,
            when (health) {
                HealthStatus.healthy -> ActivityLogSeverity.info
                HealthStatus.unhealthy -> ActivityLogSeverity.error
                HealthStatus.unknown -> ActivityLogSeverity.warning
            },
            "${entity.logText()} health changed from $previous to $health",
        )
    }
}
