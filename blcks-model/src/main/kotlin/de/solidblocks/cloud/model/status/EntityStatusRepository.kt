package de.solidblocks.cloud.model.status

import de.solidblocks.base.entities.EntityId
import de.solidblocks.base.entities.StatusId
import de.solidblocks.cloud.model.db.tables.records.EntityStatusRecord
import de.solidblocks.cloud.model.db.tables.references.ENTITY_STATUS
import org.jooq.Condition
import org.jooq.DSLContext
import org.jooq.Record
import org.jooq.impl.DSL
import org.springframework.stereotype.Repository
import java.time.Instant
import java.util.UUID

@Repository
class EntityStatusRepository(
    dsl: DSLContext,
) : TimelineRepository<EntityStatusRecord>(
        dsl,
        ENTITY_STATUS,
        ENTITY_STATUS.ID,
        ENTITY_STATUS.ENTITY,
        ENTITY_STATUS.STATUS,
        ENTITY_STATUS.TIMESTAMP,
        "latest_status",
    ) {
    final inline fun <reified S> toStatusOrDefault(
        record: Record,
        entity: UUID,
        default: S,
    ): StatusEntity<S> where S : Enum<S>, S : EntityStatusValue {
        val id =
            record.get(latestFields.field(ENTITY_STATUS.ID))
                ?: return StatusEntity(StatusId(entity), entity, default, Instant.EPOCH)

        return StatusEntity(
            StatusId(id),
            entity,
            statusValueOf(S::class.java, record.get(latestFields.field(ENTITY_STATUS.STATUS))!!) ?: default,
            record.get(latestFields.field(ENTITY_STATUS.TIMESTAMP))!!.toInstant(),
        )
    }

    fun <S> updateStatus(
        id: EntityId,
        status: S,
    ) where S : Enum<S>, S : EntityStatusValue = insert(id, status.name)

    fun <S> wasEver(
        id: EntityId,
        status: S,
    ): Boolean where S : Enum<S>, S : EntityStatusValue = hasValue(id.uuid, status.name)

    fun latest(
        id: UUID,
        condition: Condition = DSL.noCondition(),
    ) = newestRows(id, 1, condition).map { it.toRaw() }.firstOrNull()

    fun latest(ids: Collection<UUID>): Map<UUID, StatusEntityRaw> = newestRowPerEntity(ids).mapValues { (_, row) -> row.toRaw() }

    private fun EntityStatusRecord.toRaw() = StatusEntityRaw(StatusId(id!!), entity!!, status!!, timestamp!!.toInstant())
}
