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

/**
 * Shared storage shape of `entity_status` and `entity_health`: append-only
 * (id, entity, value, timestamp) rows, where reads only ever want an entity's newest
 * rows. Subclasses own the value vocabulary and the mapping to their entity type.
 *
 * The public members are explicitly `open`: the subclasses are `@Repository` beans that
 * Spring wraps in CGLIB proxies, and the allopen(spring) plugin only opens members of
 * annotated classes - a final getter here would run on the uninitialized proxy instance
 * and return null instead of delegating to the target bean.
 */
abstract class TimelineRepository<R : Record>(
    open val dsl: DSLContext,
    private val table: Table<R>,
    private val idField: TableField<R, UUID?>,
    private val entityField: TableField<R, UUID?>,
    private val valueField: TableField<R, String?>,
    private val timestampField: TableField<R, OffsetDateTime?>,
    private val alias: String,
) {
    /**
     * The alias [latestPerEntity] joins under, for reading its columns off a fetched record. The
     * derived table carries this alias and the same column names, so a field taken from here
     * resolves against the joined row.
     */
    open val latestFields: Table<R> = table.`as`(alias)

    /**
     * Derived table holding exactly the newest row of the entity in [key], for repositories to
     * LEFT JOIN in their list() queries instead of issuing a per-row lookup (N+1). Join it with
     * `on(DSL.trueCondition())` - a lateral join carries its join key in the correlated `where`.
     *
     * Correlating on [key] is what keeps it cheap: Postgres runs the subselect once per outer row,
     * walking idx_<table>_entity_timestamp_id down from that entity's newest row and stopping after
     * one. A window function cannot take the outer key, so ranking the whole table was the only way
     * it could answer, on every list and every get.
     */
    open fun latestPerEntity(key: Field<UUID?>): Table<*> =
        lateral(
            select(idField, entityField, valueField, timestampField)
                .from(table)
                .where(entityField.eq(key))
                // Id is a time-ordered UUIDv7, so it breaks timestamp ties by insertion order.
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

    /** Whether [id] ever recorded [value], anywhere in its timeline. */
    protected fun hasValue(
        id: UUID,
        value: String,
    ): Boolean =
        dsl.fetchExists(
            dsl
                .selectFrom(table)
                .where(entityField.eq(id).and(valueField.eq(value))),
        )

    /** The newest [limit] rows of [id], newest first. */
    protected fun newestRows(
        id: UUID,
        limit: Int,
        condition: Condition = DSL.noCondition(),
    ): Result<R> =
        dsl
            .selectFrom(table)
            .where(entityField.eq(id).and(condition))
            // Id is a time-ordered UUIDv7, so it breaks timestamp ties by insertion order.
            .orderBy(timestampField.desc(), idField.desc())
            .limit(limit)
            .fetch()
}
