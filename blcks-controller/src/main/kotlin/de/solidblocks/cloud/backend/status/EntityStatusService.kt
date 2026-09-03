package de.solidblocks.cloud.backend.status

import de.solidblocks.base.entities.Entity
import de.solidblocks.base.entities.EntityId
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.status.EntityStatusRepository
import de.solidblocks.cloud.model.status.EntityStatusValue
import de.solidblocks.cloud.model.status.HasEntityStatus
import de.solidblocks.cloud.model.status.StatusEntity
import de.solidblocks.cloud.model.status.StatusTone
import de.solidblocks.cloud.model.status.statusValueOf
import de.solidblocks.core.utils.isOpenApiProfile
import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.annotation.PostConstruct
import org.springframework.core.env.Environment
import org.springframework.stereotype.Component
import kotlin.reflect.KClass

/**
 * The one service touching [EntityStatusRepository] for every entity type - the CLAUDE.md rule that
 * a service owns exactly one repository does not apply here, because status is the entity-agnostic
 * concern. What keeps it honest instead is [HasEntityStatus]: the entity decides which enum its
 * status is written and read as, so no caller can record a value another one cannot parse back.
 */
@Component
class EntityStatusService(
    val repository: EntityStatusRepository,
    private val activityLogService: ActivityLogService,
    private val environment: Environment,
) {
    private val logger = KotlinLogging.logger {}

    fun <E, S> latest(entity: E): StatusEntity<S>?
        where E : Entity<*>, E : HasEntityStatus<S>, S : Enum<S>, S : EntityStatusValue =
        latest(entity.id, entity.statusType)

    fun <S> latest(
        id: EntityId,
        type: KClass<S>,
    ): StatusEntity<S>? where S : Enum<S>, S : EntityStatusValue =
        repository.latest(id.uuid)?.let { row ->
            // A stored value the entity's enum does not know is a bug, and statusValueOf logs it.
            // Reading it as "no status yet" is the safe direction: callers then skip or re-record.
            statusValueOf(type.java, row.status)?.let { StatusEntity(row.id, row.entity, it, row.timestamp) }
        }

    /** The stored row, unresolved - for callers holding a reference whose status enum they only know at runtime. */
    fun latestRaw(id: EntityId) = repository.latest(id.uuid)

    /**
     * Records the status and, when it actually changed, appends an activity log entry.
     *
     * The first status of an entity is skipped: [cleanupEphemeralData] wipes the table on every
     * boot, so without that rule a restart would log a fake change for every entity in the estate.
     *
     * The status is written before the log so that an entity type [ActivityLogService]
     * cannot attribute (see `Entity.expand`) fails the log rather than the status update.
     *
     * Takes the entity rather than an [EntityId] on purpose - the log entry needs it both
     * for the message and to resolve the resource levels it hangs off, and its [HasEntityStatus]
     * binding is what stops another entity's status from being written here.
     */
    fun <E, S> updateStatus(
        entity: E,
        status: S,
    ) where E : Entity<*>, E : HasEntityStatus<S>, S : Enum<S>, S : EntityStatusValue {
        val previous = latest(entity)?.status
        repository.updateStatus(entity.id, status)

        if (previous == null || previous.tone == StatusTone.unknown || previous == status) {
            return
        }

        activityLogService.log(
            entity,
            // Only an error tone is a problem. Pending and working are steps of normal
            // operation, so they stay info and do not fill the log with false warnings.
            when (status.tone) {
                StatusTone.error -> ActivityLogSeverity.error
                StatusTone.ok, StatusTone.pending, StatusTone.working, StatusTone.unknown -> ActivityLogSeverity.info
            },
            // "provisioner for ...", because the status is the provisioner's and not the thing's:
            // an idle server is a server nothing is provisioning, not one that does nothing
            "provisioner for ${entity.logText()} status changed from $previous to $status",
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
