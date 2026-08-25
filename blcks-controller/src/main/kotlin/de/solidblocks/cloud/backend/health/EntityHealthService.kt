package de.solidblocks.cloud.backend.health

import de.solidblocks.base.entities.Entity
import de.solidblocks.base.entities.EntityId
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.status.EntityHealthRepository
import org.springframework.stereotype.Component
import java.util.UUID

/**
 * The one service touching [EntityHealthRepository] for every entity type - like the status
 * it stores, health is the entity-agnostic concern, so the CLAUDE.md rule that a service owns
 * exactly one entity's repository does not apply.
 *
 * Unlike status, health rows survive a restart: nothing wipes them on boot.
 */
@Component
class EntityHealthService(
    val repository: EntityHealthRepository,
    private val activityLogService: ActivityLogService,
) {
    fun latest(id: EntityId) = latest(id.uuid)

    fun latest(entity: Entity<*>) = latest(entity.id)

    fun latest(id: UUID) = repository.latest(id)

    /** Whether the entity was healthy at least once; the gate a child's health check waits on. */
    fun wasEverHealthy(id: EntityId) = repository.wasEverHealthy(id)

    /** Records the health without logging - for callers holding only an id (no resource levels to attribute). */
    fun updateStatus(
        id: EntityId,
        status: HealthStatus,
    ) = repository.updateStatus(id, status)

    /**
     * Records the health and, when it actually changed, appends an activity log entry - the
     * counterpart of [de.solidblocks.cloud.backend.status.EntityStatusService.updateStatus].
     * The first health of an entity is skipped: it is the check starting to run, not a change.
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
