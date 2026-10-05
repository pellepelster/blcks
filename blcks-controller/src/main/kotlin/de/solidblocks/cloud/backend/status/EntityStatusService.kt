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
            statusValueOf(type.java, row.status)?.let { StatusEntity(row.id, row.entity, it, row.timestamp) }
        }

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

    fun latestRaw(id: EntityId) = repository.latest(id.uuid)

    fun <E, S> wasEver(
        entity: E,
        status: S,
    ): Boolean where E : Entity<*>, E : HasEntityStatus<S>, S : Enum<S>, S : EntityStatusValue = repository.wasEver(entity.id, status)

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
            when (status.tone) {
                StatusTone.error -> ActivityLogSeverity.error
                StatusTone.ok,
                StatusTone.pending,
                StatusTone.working,
                StatusTone.waiting,
                StatusTone.unknown,
                -> ActivityLogSeverity.info
            },
            "provisioner for ${entity.logText()} status changed from $previous to $status",
        )
    }

    fun <E, S> resetStatus(
        entity: E,
        status: S,
        reason: String,
    ) where E : Entity<*>, E : HasEntityStatus<S>, S : Enum<S>, S : EntityStatusValue {
        repository.updateStatus(entity.id, status)
        activityLogService.log(entity, ActivityLogSeverity.warning, reason)
    }
}
