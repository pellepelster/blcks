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
import org.springframework.stereotype.Component
import java.util.UUID
import kotlin.reflect.KClass

/**
 * The one service touching [EntityStatusRepository] for every entity type, because status is the
 * entity-agnostic concern. [HasEntityStatus] keeps it honest: the entity decides which enum its
 * status is written and read as, so no caller records a value another cannot parse.
 *
 * A status is durable: it is not cleared on boot, so it reads back after a restart as the estate
 * was left in, and [wasEver] can ask what an entity reached at some point.
 */
@Component
class EntityStatusService(
    val repository: EntityStatusRepository,
    private val activityLogService: ActivityLogService,
) {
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

    /**
     * The newest status of each entity, keyed by its uuid, in one read; what a listing indexes
     * rather than asking per row. An entity without a status is absent, as is one whose stored
     * value its enum does not know - the same "no status yet" reading [latest] gives it.
     */
    fun <E, S> latest(
        entities: Collection<E>,
    ): Map<UUID, StatusEntity<S>>
        where E : Entity<*>, E : HasEntityStatus<S>, S : Enum<S>, S : EntityStatusValue {
        val byUuid = entities.associateBy { it.id.uuid }

        return repository
            .latest(byUuid.keys)
            .mapNotNull { (uuid, row) ->
                statusValueOf(byUuid.getValue(uuid).statusType.java, row.status)?.let {
                    uuid to StatusEntity(row.id, row.entity, it, row.timestamp)
                }
            }.toMap()
    }

    /** The stored row, unresolved - for callers holding a reference whose status enum they only know at runtime. */
    fun latestRaw(id: EntityId) = repository.latest(id.uuid)

    /**
     * Whether [entity] ever reached [status]. What a job gates on when it needs a step to have
     * happened once rather than to be the state now - [de.solidblocks.cloud.backend.health.EntityHealthService.wasEverHealthy]
     * is the same gate on health.
     *
     * Takes the entity rather than an [EntityId], so its [HasEntityStatus] binding stops a caller
     * asking about a value the entity never writes.
     */
    fun <E, S> wasEver(
        entity: E,
        status: S,
    ): Boolean where E : Entity<*>, E : HasEntityStatus<S>, S : Enum<S>, S : EntityStatusValue = repository.wasEver(entity.id, status)

    /**
     * Records the status and, when it changed, appends an activity log entry.
     *
     * A status the entity already reads is not written again. A diff runs every few seconds, and a
     * row per run would grow `entity_status` without bound now that nothing clears it on boot. The
     * timeline is a record of what the entity went through, so the timestamp of a row is when the
     * entity reached that status, not when it was last observed in it. Nothing measures how old a
     * status is - unlike health, whose staleness `ServiceEnvironmentStatusService` reads from the
     * timestamp of the last reading, so health keeps a row per check.
     *
     * The first status of an entity is skipped for the log, because it is the entity being reported
     * on for the first time rather than a change. A status that really changed while the controller
     * was down is logged, because the status from before the restart is still there to compare with.
     *
     * The status is written before the log, so an entity type [ActivityLogService] cannot attribute
     * (see `Entity.expand`) fails the log rather than the status update.
     *
     * Takes the entity rather than an [EntityId]: the log entry needs it for the message and for
     * the resource levels it hangs off, and its [HasEntityStatus] binding stops another entity's
     * status being written here.
     */
    fun <E, S> updateStatus(
        entity: E,
        status: S,
    ) where E : Entity<*>, E : HasEntityStatus<S>, S : Enum<S>, S : EntityStatusValue {
        val previous = latest(entity)?.status
        if (previous == status) {
            return
        }

        repository.updateStatus(entity.id, status)

        if (previous == null || previous.tone == StatusTone.unknown) {
            return
        }

        activityLogService.log(
            entity,
            // Only an error tone is a problem. Pending, working and waiting are steps of normal
            // operation, so they stay info and do not fill the log with false warnings.
            when (status.tone) {
                StatusTone.error -> ActivityLogSeverity.error
                StatusTone.ok,
                StatusTone.pending,
                StatusTone.working,
                StatusTone.waiting,
                StatusTone.unknown,
                -> ActivityLogSeverity.info
            },
            // "provisioner for ...", because the status is the provisioner's and not the thing's:
            // an idle server is a server nothing is provisioning, not one that does nothing
            "provisioner for ${entity.logText()} status changed from $previous to $status",
        )
    }

    /**
     * Records [status] and logs [reason] as a warning, in place of the change entry of
     * [updateStatus]. For a status the controller sets, not a provisioner: that entry would name
     * the provisioner as the author of the change.
     */
    fun <E, S> resetStatus(
        entity: E,
        status: S,
        reason: String,
    ) where E : Entity<*>, E : HasEntityStatus<S>, S : Enum<S>, S : EntityStatusValue {
        repository.updateStatus(entity.id, status)
        activityLogService.log(entity, ActivityLogSeverity.warning, reason)
    }
}
