package de.solidblocks.cloud.backend.status

import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.model.entities.Entity
import de.solidblocks.cloud.model.entities.EntityId
import de.solidblocks.cloud.model.entities.logText
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.status.EntityStatus
import de.solidblocks.cloud.model.status.EntityStatusRepository
import de.solidblocks.core.utils.isOpenApiProfile
import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.annotation.PostConstruct
import org.springframework.core.env.Environment
import org.springframework.stereotype.Component
import java.util.UUID

@Component
class EntityStatusService(
    val repository: EntityStatusRepository,
    private val activityLogService: ActivityLogService,
    private val environment: Environment,
) {
    private val logger = KotlinLogging.logger {}

    fun latest(entity: Entity<*>) = latest(entity.id)

    fun latest(id: EntityId) = latest(id.uuid)

    fun latest(id: UUID) = repository.latest(id)

    /**
     * Records the status and, when it actually changed, appends an activity log entry.
     *
     * Transitions out of [EntityStatus.unknown] are skipped: [cleanupEphemeralData] wipes
     * the table on every boot, so without that rule a restart would log a fake change for
     * every entity in the estate. An entity that has no status row yet reads as `unknown`
     * and takes the same path, so its first status is silent too.
     *
     * The status is written before the log so that an entity type [ActivityLogService]
     * cannot attribute (see `Entity.expand`) fails the log rather than the status update.
     *
     * Takes the entity rather than an [EntityId] on purpose — the log entry needs it both
     * for the message and to resolve the resource levels it hangs off.
     */
    fun updateStatus(
        entity: Entity<*>,
        status: EntityStatus,
    ) {
        val previous = latest(entity)?.status ?: EntityStatus.unknown
        repository.updateStatus(entity.id, status)

        if (previous == EntityStatus.unknown || previous == status) {
            return
        }

        activityLogService.log(
            entity,
            when (status) {
                EntityStatus.error -> ActivityLogSeverity.error
                EntityStatus.ok -> ActivityLogSeverity.info
                EntityStatus.unknown -> ActivityLogSeverity.info
                EntityStatus.working -> ActivityLogSeverity.warning
                EntityStatus.pending -> ActivityLogSeverity.warning
            },
            "${entity.logText()} status changed from $previous to $status",
        )
    }

    @PostConstruct
    fun cleanupEphemeralData() {
        if (environment.isOpenApiProfile()) {
            return
        }

        logger.info { "cleaning up all status information" }
        repository.cleanupEphemeralData()
    }
}
