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

/**
 * The one service touching [EntityHealthRepository] for every entity type, because health is the
 * entity-agnostic concern. Unlike status, health rows survive a restart.
 */
@Component
class EntityHealthService(
    val repository: EntityHealthRepository,
    private val activityLogService: ActivityLogService,
) {
    fun latest(id: EntityId) = latest(id.uuid)

    fun latest(entity: Entity<*>) = latest(entity.id)

    fun latest(id: UUID) = repository.latest(id)

    /** The newest health of each entity in [ids], keyed by its uuid, in one read; an entity without one is absent. */
    fun latest(ids: Collection<EntityId>): Map<UUID, HealthEntity> = repository.latest(ids.map { it.uuid })

    /** Whether the entity was healthy at least once; the gate a child's health check waits on. */
    fun wasEverHealthy(id: EntityId) = repository.wasEverHealthy(id)

    /** Records the health without logging - for callers holding only an id (no resource levels to attribute). */
    fun updateStatus(
        id: EntityId,
        status: HealthStatus,
    ) = repository.updateStatus(id, status)

    /**
     * Records the health and, when it changed, appends an activity log entry, like
     * [de.solidblocks.cloud.backend.status.EntityStatusService.updateStatus]. The first health of
     * an entity is skipped, because it is the check starting rather than a change.
     */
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
