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

    /**
     * Appends a status row. The table is durable: it is never cleared on boot, so a status read
     * after a restart is the one the estate was left in, and a timeline can be asked what an entity
     * ever reached (see [wasEver]).
     *
     * Append only where the value changed, which is `EntityStatusService.updateStatus`'s job: a
     * diff runs every few seconds and a row for every run would grow the table without bound.
     */
    fun <S> updateStatus(
        id: EntityId,
        status: S,
    ) where S : Enum<S>, S : EntityStatusValue = insert(id, status.name)

    /**
     * Whether [id] ever recorded [status], anywhere in its timeline. The gate a job waits on when
     * it needs a step to have happened once rather than to be the state now; [EntityHealthRepository]
     * has the same shape in `wasEverHealthy`.
     *
     * Only meaningful because the table survives a restart, see the note on [updateStatus].
     */
    fun <S> wasEver(
        id: EntityId,
        status: S,
    ): Boolean where S : Enum<S>, S : EntityStatusValue = hasValue(id.uuid, status.name)

    fun latest(
        id: UUID,
        condition: Condition = DSL.noCondition(),
    ) = newestRows(id, 1, condition).map { it.toRaw() }.firstOrNull()

    /** The newest status of each entity in [ids], keyed by entity, in one query; see [newestRowPerEntity]. */
    fun latest(ids: Collection<UUID>): Map<UUID, StatusEntityRaw> = newestRowPerEntity(ids).mapValues { (_, row) -> row.toRaw() }

    private fun EntityStatusRecord.toRaw() = StatusEntityRaw(StatusId(id!!), entity!!, status!!, timestamp!!.toInstant())
}
