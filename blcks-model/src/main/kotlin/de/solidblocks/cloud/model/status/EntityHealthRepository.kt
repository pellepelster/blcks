package de.solidblocks.cloud.model.status

import de.solidblocks.base.entities.EntityId
import de.solidblocks.base.entities.HealthId
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.model.db.tables.records.EntityHealthRecord
import de.solidblocks.cloud.model.db.tables.references.ENTITY_HEALTH
import org.jooq.DSLContext
import org.jooq.Record
import org.springframework.stereotype.Repository
import java.time.Instant
import java.util.UUID

@Repository
class EntityHealthRepository(
    dsl: DSLContext,
) : TimelineRepository<EntityHealthRecord>(
        dsl,
        ENTITY_HEALTH,
        ENTITY_HEALTH.ID,
        ENTITY_HEALTH.ENTITY,
        ENTITY_HEALTH.STATUS,
        ENTITY_HEALTH.TIMESTAMP,
        "latest_health",
    ) {
    /**
     * Maps the [latestPerEntity] fields of a joined [record] to a [HealthEntity], falling back to
     * the default `unknown` health when the LEFT JOIN produced no matching row. The fallback is
     * deterministic (entity-derived id, epoch timestamp) so re-reads of the same entity compare
     * equal - the guarantee `ModelConstants.modelNow` exists for.
     */
    fun toHealthOrDefault(
        record: Record,
        entity: UUID,
    ): HealthEntity {
        val id =
            record.get(latestPerEntity.field(ENTITY_HEALTH.ID))
                ?: return HealthEntity(HealthId(entity), entity, HealthStatus.unknown, Instant.EPOCH)

        return HealthEntity(
            HealthId(id),
            entity,
            HealthStatus.valueOf(record.get(latestPerEntity.field(ENTITY_HEALTH.STATUS))!!),
            record.get(latestPerEntity.field(ENTITY_HEALTH.TIMESTAMP))!!.toInstant(),
        )
    }

    fun updateStatus(
        id: EntityId,
        status: HealthStatus,
    ) = insert(id, status.name)

    fun list(
        id: EntityId,
        limit: Int,
    ) = list(id.uuid, limit)

    fun list(
        id: UUID,
        limit: Int,
    ) = newestRows(id, limit)
        .map {
            HealthEntity(
                HealthId(it.id!!),
                it.entity!!,
                HealthStatus.valueOf(it.status!!),
                it.timestamp!!.toInstant(),
            )
        }

    /**
     * Whether [id] was healthy at least once. A child's health check waits for this instead of the
     * parent's current health: while the parent comes up for the first time the child cannot answer
     * yet, and probing it then records an unhealthy that says nothing about the child.
     */
    fun wasEverHealthy(id: EntityId) = wasEverHealthy(id.uuid)

    fun wasEverHealthy(id: UUID) = hasValue(id, HealthStatus.healthy.name)

    fun latest(id: EntityId) = latest(id.uuid)

    fun latest(id: UUID) = list(id, 1).firstOrNull()
}
