package de.solidblocks.cloud.model.status

import de.solidblocks.base.entities.EntityId
import de.solidblocks.base.entities.StatusId
import de.solidblocks.cloud.model.db.tables.records.EntityStatusRecord
import de.solidblocks.cloud.model.db.tables.references.ENTITY_STATUS
import de.solidblocks.cloud.model.db.tables.references.TAKEOUTS
import org.jooq.Condition
import org.jooq.DSLContext
import org.jooq.Record
import org.jooq.impl.DSL
import org.springframework.stereotype.Repository
import java.time.Instant
import java.util.UUID

/**
 * The one repository backing `entity_status` for every entity type: the status vocabulary is per
 * entity, the storage is not. The caller decides which enum a row belongs to through
 * [HasEntityStatus]; this class sees names only.
 */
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
    /**
     * Maps the [latestFields] of a joined [record] to a [StatusEntity], falling back to [default]
     * when the LEFT JOIN found no row. The fallback is deterministic - entity-derived id, epoch
     * timestamp - so re-reads of one entity compare equal.
     *
     * A stored value [S] cannot parse falls back to [default] rather than throwing, so one stale
     * row does not take a whole page down. [statusValueOf] logs it.
     */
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

    /**
     * Clears the table on boot: a status is an observation a job re-records on its next run, so an
     * old one would report the estate as it was before the restart.
     *
     * A takeout is the only exception. Its status is the outcome of a one-shot export that no job
     * recomputes, and the sweeps read it back long after a boot. Named here rather than left to
     * each writer, because forgetting it at a call site would lose the history silently.
     */
    fun cleanupEphemeralData() {
        dsl
            .deleteFrom(ENTITY_STATUS)
            .where(ENTITY_STATUS.ENTITY.notIn(dsl.select(TAKEOUTS.ID).from(TAKEOUTS)))
            .execute()
    }

    fun latest(
        id: UUID,
        condition: Condition = DSL.noCondition(),
    ) = newestRows(id, 1, condition)
        .map {
            StatusEntityRaw(
                StatusId(it.id!!),
                it.entity!!,
                it.status!!,
                it.timestamp!!.toInstant(),
            )
        }.firstOrNull()
}
