package de.solidblocks.cloud.model.status

import de.solidblocks.base.entities.EntityId
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelConstants.newId
import org.jooq.Condition
import org.jooq.DSLContext
import org.jooq.Record
import org.jooq.Result
import org.jooq.Table
import org.jooq.TableField
import org.jooq.impl.DSL
import org.jooq.impl.DSL.partitionBy
import org.jooq.impl.DSL.rowNumber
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
    alias: String,
) {
    // Derived table exposing exactly the latest row per entity, for repositories to
    // LEFT JOIN in their list() queries instead of issuing a per-row lookup (N+1). ROW_NUMBER
    // reproduces the `timestamp DESC, id DESC` tie-break of newestRows() - group-by-max would
    // fan out to duplicate rows on equal timestamps.
    open val latestPerEntity: Table<*> =
        run {
            val rn =
                rowNumber()
                    .over(
                        partitionBy(entityField)
                            .orderBy(timestampField.desc(), idField.desc()),
                    ).`as`("rn")

            val ranked =
                select(idField, entityField, valueField, timestampField, rn)
                    .from(table)
                    .asTable("ranked")

            select(
                ranked.field(idField),
                ranked.field(entityField),
                ranked.field(valueField),
                ranked.field(timestampField),
            ).from(ranked)
                .where(ranked.field(rn)!!.eq(1))
                .asTable(alias)
        }

    /** The entity column of [latestPerEntity], used as the join key against a parent table's id. */
    open fun latestPerEntityKey() = latestPerEntity.field(entityField)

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
