package de.solidblocks.cloud.model.status

import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.db.tables.references.ENTITY_HEALTH
import de.solidblocks.cloud.model.entities.EntityId
import de.solidblocks.cloud.model.entities.HealthId
import org.jooq.DSLContext
import org.jooq.Record
import org.jooq.Table
import org.jooq.impl.DSL.partitionBy
import org.jooq.impl.DSL.rowNumber
import org.jooq.impl.DSL.select
import org.springframework.stereotype.Repository
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID

@Repository
class EntityHealthRepository(
    val dsl: DSLContext,
) {
    // Derived table exposing exactly the latest health row per entity, for repositories to
    // LEFT JOIN in their list() queries instead of issuing a per-row lookup (N+1). ROW_NUMBER
    // reproduces the `timestamp DESC, id DESC` tie-break of latest()/list() — group-by-max
    // would fan out to duplicate rows on equal timestamps.
    val latestHealth: Table<*> =
        run {
            val rn =
                rowNumber()
                    .over(
                        partitionBy(ENTITY_HEALTH.ENTITY)
                            .orderBy(ENTITY_HEALTH.TIMESTAMP.desc(), ENTITY_HEALTH.ID.desc()),
                    ).`as`("rn")

            val ranked =
                select(ENTITY_HEALTH.ID, ENTITY_HEALTH.ENTITY, ENTITY_HEALTH.STATUS, ENTITY_HEALTH.TIMESTAMP, rn)
                    .from(ENTITY_HEALTH)
                    .asTable("ranked")

            select(
                ranked.field(ENTITY_HEALTH.ID),
                ranked.field(ENTITY_HEALTH.ENTITY),
                ranked.field(ENTITY_HEALTH.STATUS),
                ranked.field(ENTITY_HEALTH.TIMESTAMP),
            ).from(ranked)
                .where(ranked.field(rn)!!.eq(1))
                .asTable("latest_health")
        }

    /** The entity column of [latestHealth], used as the join key against a parent table's id. */
    fun latestHealthEntity() = latestHealth.field(ENTITY_HEALTH.ENTITY)

    /**
     * Maps the [latestHealth] fields of a joined [record] to a [HealthEntity], falling back to the
     * default `unknown` health when the LEFT JOIN produced no matching row (same default as
     * [latestWithDefault]).
     */
    fun toHealthOrDefault(
        record: Record,
        entity: UUID,
    ): HealthEntity {
        val id =
            record.get(latestHealth.field(ENTITY_HEALTH.ID))
                ?: return HealthEntity(HealthId(newId()), entity, EntityHealthStatus.unknown, Instant.now())

        return HealthEntity(
            HealthId(id),
            entity,
            EntityHealthStatus.valueOf(record.get(latestHealth.field(ENTITY_HEALTH.STATUS))!!),
            record.get(latestHealth.field(ENTITY_HEALTH.TIMESTAMP))!!.toInstant(ZoneOffset.UTC),
        )
    }

    fun updateStatus(
        id: EntityId,
        status: EntityHealthStatus,
    ) {
        dsl
            .insertInto(ENTITY_HEALTH)
            .columns(ENTITY_HEALTH.ID, ENTITY_HEALTH.ENTITY, ENTITY_HEALTH.STATUS, ENTITY_HEALTH.TIMESTAMP)
            .values(newId(), id.uuid, status.toString(), modelNow())
            .execute()
    }

    fun cleanupEphemeralData() {
        dsl.deleteFrom(ENTITY_HEALTH).execute()
    }

    fun list(
        id: EntityId,
        limit: Int,
    ) = list(id.uuid, limit)

    fun list(
        id: UUID,
        limit: Int,
    ) = dsl
        .selectFrom(ENTITY_HEALTH)
        .where(ENTITY_HEALTH.ENTITY.eq(id))
        // Id is a time-ordered UUIDv7, so it breaks timestamp ties by insertion order.
        .orderBy(ENTITY_HEALTH.TIMESTAMP.desc(), ENTITY_HEALTH.ID.desc())
        .limit(limit)
        .fetch()
        .map {
            HealthEntity(
                HealthId(it.id!!),
                it.entity!!,
                EntityHealthStatus.valueOf(it.status!!),
                it.timestamp!!.toInstant(ZoneOffset.UTC),
            )
        }

    fun latest(id: EntityId) = latest(id.uuid)

    fun latest(id: UUID) = list(id, 1).firstOrNull()

    fun latestWithDefault(id: UUID) =
        list(id, 1).firstOrNull() ?: HealthEntity(
            HealthId(newId()),
            id,
            EntityHealthStatus.unknown,
            Instant.now(),
        )
}
