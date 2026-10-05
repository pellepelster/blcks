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

    open fun listVersions(id: ID): List<Version> =
        dsl
            .selectFrom(table)
            .where(ownerCondition(id))
            .orderBy(versionField.asc())
            .fetch()
            .map { Version(it.get(versionField)!!, it.get(created)!!.toInstant()) }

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
