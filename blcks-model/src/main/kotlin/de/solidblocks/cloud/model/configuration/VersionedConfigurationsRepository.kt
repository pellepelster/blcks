package de.solidblocks.cloud.model.configuration

import de.solidblocks.base.entities.EntityId
import de.solidblocks.cloud.model.ModelConstants.modelNow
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
 * Storage for an entity's versioned configuration documents: one table per owning entity kind,
 * each row a full jsonb document at a version. The concrete subclass binds its table and columns
 * (see `ServiceConfigurationsRepository`); a second owner is a constructor call away, which is the
 * intended generalization - of the code, not the table. One table per owner is what lets the owner
 * column be a real foreign key and the `(owner, version)` pair a referencable primary key, which
 * the generic `configuration_values` store this replaced could never offer.
 *
 * Deliberately storage only: version *allocation* belongs to the owner's row (e.g.
 * `services.version`), whose row lock serializes concurrent writers - so there is no counter and
 * no lock here, and [write] takes the version it is handed.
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

    private fun ownerCondition(id: ID) = owner.eq(id.uuid)
}
