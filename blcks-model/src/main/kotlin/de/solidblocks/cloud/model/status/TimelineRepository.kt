package de.solidblocks.cloud.model.status

import de.solidblocks.base.entities.EntityId
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelConstants.newId
import org.jooq.Condition
import org.jooq.DSLContext
import org.jooq.Field
import org.jooq.Record
import org.jooq.Result
import org.jooq.Table
import org.jooq.TableField
import org.jooq.impl.DSL
import org.jooq.impl.DSL.lateral
import org.jooq.impl.DSL.select
import java.time.OffsetDateTime
import java.util.UUID

abstract class TimelineRepository<R : Record>(
    open val dsl: DSLContext,
    private val table: Table<R>,
    private val idField: TableField<R, UUID?>,
    private val entityField: TableField<R, UUID?>,
    private val valueField: TableField<R, String?>,
    private val timestampField: TableField<R, OffsetDateTime?>,
    private val alias: String,
) {
    open val latestFields: Table<R> = table.`as`(alias)

    open fun latestPerEntity(key: Field<UUID?>): Table<*> =
        lateral(
            select(idField, entityField, valueField, timestampField)
                .from(table)
                .where(entityField.eq(key))
                .orderBy(timestampField.desc(), idField.desc())
                .limit(1),
        ).asTable(alias)

    protected fun insert(
        id: EntityId,
        value: String,
    ) {
        dsl
            .insertInto(table)
            .columns(idField, entityField, valueField, timestampField)
            .values(newId(), id.uuid, value, modelNow())
            .execute()
    }

    protected fun hasValue(
        id: UUID,
        value: String,
    ): Boolean =
        dsl.fetchExists(
            dsl
                .selectFrom(table)
                .where(entityField.eq(id).and(valueField.eq(value))),
        )

    protected fun newestRowPerEntity(ids: Collection<UUID>): Map<UUID, R> {
        if (ids.isEmpty()) {
            return emptyMap()
        }

        return dsl
            .select(table.asterisk())
            .distinctOn(entityField)
            .from(table)
            .where(entityField.`in`(ids))
            .orderBy(entityField.asc(), timestampField.desc(), idField.desc())
            .fetchInto(table)
            .associateBy { it.get(entityField)!! }
    }

    protected fun newestRows(
        id: UUID,
        limit: Int,
        condition: Condition = DSL.noCondition(),
    ): Result<R> =
        dsl
            .selectFrom(table)
            .where(entityField.eq(id).and(condition))
            .orderBy(timestampField.desc(), idField.desc())
            .limit(limit)
            .fetch()
}
