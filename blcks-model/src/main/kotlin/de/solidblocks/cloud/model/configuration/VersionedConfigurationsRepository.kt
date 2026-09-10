package de.solidblocks.cloud.model.configuration

import de.solidblocks.base.entities.EntityId
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.Page
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.jooq.DSLContext
import org.jooq.JSONB
import org.jooq.Record
import org.jooq.Table
import org.jooq.TableField
import java.time.Instant
import java.time.OffsetDateTime
import java.util.UUID

/**
 * Storage for an entity's versioned configuration documents: one table per owning entity kind, each
 * row a full jsonb document at a version. The subclass binds its table and columns (see
 * `ServiceConfigurationsRepository`), so a second owner is a constructor call away. One table per
 * owner makes the owner column a real foreign key and `(owner, version)` a referencable primary
 * key, which the generic `configuration_values` store this replaced could not offer.
 *
 * Storage only: version allocation belongs to the owner's row, whose row lock serializes concurrent
 * writers, so there is no counter here and [write] takes the version it is handed.
 */
abstract class VersionedConfigurationsRepository<R : Record, ID : EntityId>(
    protected val dsl: DSLContext,
    private val table: Table<R>,
    private val owner: TableField<R, UUID?>,
    private val versionField: TableField<R, Int?>,
    private val document: TableField<R, JSONB?>,
    private val created: TableField<R, OffsetDateTime?>,
) {
    data class Version(
        val version: Int,
        val timestamp: Instant,
    )

    private val json = Json

    open fun write(
        id: ID,
        version: Int,
        values: Map<String, Any>,
    ) {
        dsl
            .insertInto(table)
            .columns(owner, versionField, document, created)
            .values(
                id.uuid,
                version,
                JSONB.jsonb(json.encodeToString(JsonObject.serializer(), values.toJsonElement() as JsonObject)),
                modelNow(),
            ).execute()
    }

    /**
     * The document at [version], or the newest one when it is null. Exact match: every version
     * writes a full document, so there is no "as of" walk to older versions.
     */
    open fun read(
        id: ID,
        version: Int? = null,
    ): Map<String, Any>? {
        val row =
            dsl
                .selectFrom(table)
                .where(ownerCondition(id).let { condition -> version?.let { condition.and(versionField.eq(it)) } ?: condition })
                .orderBy(versionField.desc())
                .limit(1)
                .fetchOne() ?: return null

        val element = json.parseToJsonElement(row.get(document)!!.data())
        check(element is JsonObject) { "configuration document of ${id.uuid} is not an object" }

        @Suppress("UNCHECKED_CAST")
        return element.toPlainValue() as Map<String, Any>
    }

    /** The stored versions of [id], oldest first. */
    open fun listVersions(id: ID): List<Version> =
        dsl
            .selectFrom(table)
            .where(ownerCondition(id))
            .orderBy(versionField.asc())
            .fetch()
            .map { Version(it.get(versionField)!!, it.get(created)!!.toInstant()) }

    /**
     * One page of the stored versions of [id], newest first, which is what a reader of a history
     * wants: the newest version is the configuration the service has now.
     *
     * The version number is unique within one owner, so ordering by it alone is already total and
     * a page reads the same twice.
     */
    open fun pageVersions(
        id: ID,
        page: Int,
        pageSize: Int,
    ): Page<Version> =
        Page(
            items =
                dsl
                    .selectFrom(table)
                    .where(ownerCondition(id))
                    .orderBy(versionField.desc())
                    .limit(pageSize)
                    .offset(page * pageSize)
                    .fetch()
                    .map { Version(it.get(versionField)!!, it.get(created)!!.toInstant()) },
            total = dsl.fetchCount(table, ownerCondition(id)).toLong(),
            page = page,
            pageSize = pageSize,
        )

    private fun ownerCondition(id: ID) = owner.eq(id.uuid)
}
