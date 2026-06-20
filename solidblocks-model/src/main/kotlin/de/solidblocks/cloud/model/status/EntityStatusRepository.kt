package de.solidblocks.cloud.model.status

import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.db.tables.references.ENTITY_STATUS
import de.solidblocks.cloud.model.entities.EntityId
import de.solidblocks.cloud.model.entities.StatusId
import org.jooq.Condition
import org.jooq.DSLContext
import org.jooq.impl.DSL
import org.springframework.stereotype.Repository
import java.time.ZoneOffset
import java.util.UUID

@Repository
class EntityStatusRepository(
    val dsl: DSLContext,
) {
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
        .offset(0)
        .fetch()
        .map {
            StatusEntity(
                StatusId(it.id!!),
                EntityStatus.valueOf(it.status!!),
                it.timestamp!!.toInstant(ZoneOffset.UTC),
            )
        }.firstOrNull()
}
