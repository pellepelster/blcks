package de.solidblocks.cloud.model.status

import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.db.tables.references.ENTITY_STATUS
import de.solidblocks.cloud.model.entities.EntityId
import de.solidblocks.cloud.model.entities.StatusId
import org.jooq.Condition
import org.jooq.DSLContext
import org.jooq.Record
import org.jooq.Table
import org.jooq.impl.DSL
import org.jooq.impl.DSL.partitionBy
import org.jooq.impl.DSL.rowNumber
import org.jooq.impl.DSL.select
import org.springframework.stereotype.Repository
import java.time.Instant
import java.util.UUID

@Repository
class EntityStatusRepository(
    val dsl: DSLContext,
) {
    // Derived table exposing exactly the latest status row per entity, for repositories to
    // LEFT JOIN in their list() queries instead of issuing a per-row lookup (N+1). ROW_NUMBER
    // reproduces the `timestamp DESC, id DESC` tie-break of latest() — group-by-max would fan
    // out to duplicate rows on equal timestamps.
    val latestStatus: Table<*> =
        run {
            val rn =
                rowNumber()
                    .over(
                        partitionBy(ENTITY_STATUS.ENTITY)
                            .orderBy(ENTITY_STATUS.TIMESTAMP.desc(), ENTITY_STATUS.ID.desc()),
                    ).`as`("rn")

            val ranked =
                select(ENTITY_STATUS.ID, ENTITY_STATUS.ENTITY, ENTITY_STATUS.STATUS, ENTITY_STATUS.TIMESTAMP, rn)
                    .from(ENTITY_STATUS)
                    .asTable("ranked")

            select(
                ranked.field(ENTITY_STATUS.ID),
                ranked.field(ENTITY_STATUS.ENTITY),
                ranked.field(ENTITY_STATUS.STATUS),
                ranked.field(ENTITY_STATUS.TIMESTAMP),
            ).from(ranked)
                .where(ranked.field(rn)!!.eq(1))
                .asTable("latest_status")
        }

    /** The entity column of [latestStatus], used as the join key against a parent table's id. */
    fun latestStatusEntity() = latestStatus.field(ENTITY_STATUS.ENTITY)

    /**
     * Maps the [latestStatus] fields of a joined [record] to a [StatusEntity], falling back to the
     * default `unknown` status when the LEFT JOIN produced no matching row. The fallback is
     * deterministic (entity-derived id, epoch timestamp) so re-reads of the same entity compare
     * equal — the guarantee `ModelConstants.modelNow` exists for.
     */
    fun toStatusOrDefault(
        record: Record,
        entity: UUID,
    ): StatusEntity {
        val id =
            record.get(latestStatus.field(ENTITY_STATUS.ID))
                ?: return StatusEntity(StatusId(entity), entity, EntityStatus.unknown, Instant.EPOCH)

        return StatusEntity(
            StatusId(id),
            entity,
            EntityStatus.valueOf(record.get(latestStatus.field(ENTITY_STATUS.STATUS))!!),
            record.get(latestStatus.field(ENTITY_STATUS.TIMESTAMP))!!.toInstant(),
        )
    }

    fun updateStatus(
        id: EntityId,
        status: EntityStatus,
    ) {
        dsl
            .insertInto(ENTITY_STATUS)
            .columns(ENTITY_STATUS.ID, ENTITY_STATUS.ENTITY, ENTITY_STATUS.STATUS, ENTITY_STATUS.TIMESTAMP)
            .values(newId(), id.uuid, status.name, modelNow())
            .execute()
    }

    fun cleanupEphemeralData() {
        dsl.deleteFrom(ENTITY_STATUS).execute()
    }

    fun latest(
        id: UUID,
        condition: Condition = DSL.noCondition(),
    ) = dsl
        .selectFrom(ENTITY_STATUS)
        .where(ENTITY_STATUS.ENTITY.eq(id).and(condition))
        // Id is a time-ordered UUIDv7, so it breaks timestamp ties by insertion order.
        .orderBy(ENTITY_STATUS.TIMESTAMP.desc(), ENTITY_STATUS.ID.desc())
        .limit(1)
        .fetch()
        .map {
            StatusEntity(
                StatusId(it.id!!),
                it.entity!!,
                EntityStatus.valueOf(it.status!!),
                it.timestamp!!.toInstant(),
            )
        }.firstOrNull()
}
