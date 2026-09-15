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
 * The shared shape of `entity_status` and `entity_health`: append-only (id, entity, value,
 * timestamp) rows, where a read wants an entity's newest rows. Subclasses own the value vocabulary
 * and the mapping to their entity type.
 *
 * The public members are explicitly `open`. The subclasses are `@Repository` beans Spring wraps in
 * CGLIB proxies, and the allopen(spring) plugin opens members of annotated classes only, so a final
 * getter here would run on the uninitialized proxy and return null.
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
     * derived table carries this alias and the same column names.
     */
    open val latestFields: Table<R> = table.`as`(alias)

    /**
     * A derived table holding the newest row of the entity in [key], to LEFT JOIN in a list()
     * query instead of a per-row lookup. Join it with `on(DSL.trueCondition())`, because a lateral
     * join carries its key in the correlated `where`.
     *
     * Correlating on [key] keeps it cheap: Postgres runs the subselect once per outer row, walking
     * idx_<table>_entity_timestamp_id down from that entity's newest row. A window function cannot
     * take the outer key and would rank the whole table.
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

    /**
     * The newest row of each entity in [ids], keyed by entity; an entity without a row is absent.
     * One query for a listing, where [newestRows] per row would be one each. `DISTINCT ON` walks
     * the same index [latestPerEntity] does, and the id breaks a timestamp tie the same way.
     */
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
