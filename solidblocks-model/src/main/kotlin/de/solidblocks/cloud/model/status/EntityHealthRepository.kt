package de.solidblocks.cloud.model.status

import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.db.tables.references.ENTITY_HEALTH
import de.solidblocks.cloud.model.entities.EntityId
import de.solidblocks.cloud.model.entities.HealthId
import org.jooq.DSLContext
import org.springframework.stereotype.Repository
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID

@Repository
class EntityHealthRepository(
    val dsl: DSLContext,
) {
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
        .offset(0)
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
