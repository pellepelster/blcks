package de.solidblocks.cloud.model.configuration

import de.solidblocks.base.entities.EntityId
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.db.tables.records.ConfigurationValuesRecord
import de.solidblocks.cloud.model.db.tables.references.CONFIGURATION_VALUES
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.serializer
import org.jooq.Condition
import org.jooq.DSLContext
import org.jooq.JSONB
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionSynchronizationManager
import java.time.Instant
import java.util.UUID

/**
 * Stores versioned configuration values as jsonb documents, one row per version. A value is
 * scoped by (entity, name); the entity-only overloads address unnamed marker rows, the
 * name-only overloads global values. Every setter returns the version it created.
 */
@Repository
class ConfigurationRepository(
    val dsl: DSLContext,
) {
    data class Version(
        val version: Int,
        val timestamp: Instant,
    )

    private val json = Json

    fun latestVersion(
        name: String,
        id: EntityId? = null,
    ) = latestRow(id?.uuid, name)?.toVersion()

    fun latestVersion(id: EntityId) = latestRow(id.uuid, null)?.toVersion()

    fun version(
        id: EntityId,
        version: Int?,
    ): Version? {
        if (version == null) {
            return latestVersion(id)
        }

        return dsl
            .selectFrom(CONFIGURATION_VALUES)
            .where(scopeCondition(id.uuid, null).and(CONFIGURATION_VALUES.VERSION.eq(version)))
            .fetchOne()
            ?.toVersion()
    }

    fun listVersions(
        name: String,
        id: EntityId,
    ): List<Version> =
        dsl
            .selectFrom(CONFIGURATION_VALUES)
            .where(scopeCondition(id.uuid, name))
            .orderBy(CONFIGURATION_VALUES.VERSION.asc())
            .fetch()
            .map { it.toVersion() }

    fun hasValue(
        name: String,
        id: EntityId? = null,
    ) = latestRow(id?.uuid, name) != null

    fun hasValue(id: EntityId) = latestRow(id.uuid, null) != null

    fun latestJson(
        name: String?,
        id: EntityId? = null,
        version: Int? = null,
    ): JsonElement? = latestRow(id?.uuid, name, version)?.configValue?.data()?.let { json.parseToJsonElement(it) }

    @Transactional
    fun setJson(
        name: String?,
        id: EntityId?,
        value: JsonElement?,
    ): Int {
        if (id == null && name == null) {
            throw RuntimeException("invalid configuration value condition")
        }

        acquireScopeLock(id, name)

        val nextVersion = (latestRow(id?.uuid, name)?.version ?: -1) + 1

        dsl
            .insertInto(CONFIGURATION_VALUES)
            .columns(
                CONFIGURATION_VALUES.ID,
                CONFIGURATION_VALUES.ENTITY,
                CONFIGURATION_VALUES.NAME,
                CONFIGURATION_VALUES.CONFIG_VALUE,
                CONFIGURATION_VALUES.VERSION,
                CONFIGURATION_VALUES.TIMESTAMP,
            ).values(
                newId(),
                id?.uuid,
                name,
                value?.let { JSONB.jsonb(json.encodeToString(JsonElement.serializer(), it)) },
                nextVersion,
                modelNow(),
            ).execute()

        return nextVersion
    }

    fun latestString(
        name: String,
        id: EntityId? = null,
        version: Int? = null,
    ) = latestPrimitive(name, id, version)?.content

    fun latestString(id: EntityId) = (latestJson(null, id) as JsonPrimitive?)?.content

    fun latestBoolean(
        name: String,
        id: EntityId? = null,
        version: Int? = null,
    ) = latestPrimitive(name, id, version)?.boolean

    fun latestInt(
        name: String,
        id: EntityId? = null,
        version: Int? = null,
    ) = latestPrimitive(name, id, version)?.int

    @Transactional
    fun setValue(
        name: String,
        value: String? = null,
    ) = setJson(name, null, value?.let { JsonPrimitive(it) })

    @Transactional
    fun setValue(
        name: String,
        id: EntityId,
        value: String? = null,
    ) = setJson(name, id, value?.let { JsonPrimitive(it) })

    @Transactional
    fun setValue(
        id: EntityId,
        value: String? = null,
    ) = setJson(null, id, value?.let { JsonPrimitive(it) })

    @Transactional
    fun setValue(
        name: String,
        value: Boolean,
    ) = setJson(name, null, JsonPrimitive(value))

    @Transactional
    fun setValue(
        name: String,
        id: EntityId,
        value: Boolean,
    ) = setJson(name, id, JsonPrimitive(value))

    @Transactional
    fun setValue(
        name: String,
        value: Int,
    ) = setJson(name, null, JsonPrimitive(value))

    @Transactional
    fun setValue(
        name: String,
        id: EntityId,
        value: Int,
    ) = setJson(name, id, JsonPrimitive(value))

    fun latestMap(
        name: String,
        id: EntityId? = null,
        version: Int? = null,
    ): Map<String, Any?>? {
        val element = latestJson(name, id, version) ?: return null
        check(element is JsonObject) { "configuration value '$name' is not an object" }

        @Suppress("UNCHECKED_CAST")
        return element.toPlainValue() as Map<String, Any?>
    }

    @Transactional
    fun setValue(
        name: String,
        values: Map<String, Any>,
    ) = setJson(name, null, values.toJsonElement())

    @Transactional
    fun setValue(
        name: String,
        id: EntityId?,
        values: Map<String, Any>,
    ) = setJson(name, id, values.toJsonElement())

    @Transactional
    fun <T> setObject(
        name: String,
        id: EntityId?,
        value: T,
        serializer: KSerializer<T>,
    ) = setJson(name, id, json.encodeToJsonElement(serializer, value))

    final inline fun <reified T> setObject(
        name: String,
        id: EntityId? = null,
        value: T,
    ) = setObject(name, id, value, serializer<T>())

    @Transactional
    fun <T> setList(
        name: String,
        id: EntityId?,
        values: List<T>,
        serializer: KSerializer<T>,
    ) = setJson(name, id, json.encodeToJsonElement(ListSerializer(serializer), values))

    final inline fun <reified T> setList(
        name: String,
        id: EntityId? = null,
        values: List<T>,
    ) = setList(name, id, values, serializer<T>())

    fun <T> latestObject(
        name: String,
        id: EntityId?,
        version: Int?,
        serializer: KSerializer<T>,
    ): T? = latestJson(name, id, version)?.let { json.decodeFromJsonElement(serializer, it) }

    final inline fun <reified T> latestObject(
        name: String,
        id: EntityId? = null,
        version: Int? = null,
    ): T? = latestObject(name, id, version, serializer<T>())

    fun <T> latestList(
        name: String,
        id: EntityId?,
        version: Int?,
        serializer: KSerializer<T>,
    ): List<T>? = latestJson(name, id, version)?.let { json.decodeFromJsonElement(ListSerializer(serializer), it) }

    final inline fun <reified T> latestList(
        name: String,
        id: EntityId? = null,
        version: Int? = null,
    ): List<T>? = latestList(name, id, version, serializer<T>())

    private fun latestPrimitive(
        name: String,
        id: EntityId?,
        version: Int?,
    ): JsonPrimitive? {
        val element = latestJson(name, id, version) ?: return null
        check(element is JsonPrimitive) { "configuration value '$name' is not a scalar" }
        return element
    }

    private fun scopeCondition(
        id: UUID?,
        name: String?,
    ): Condition {
        if (id == null && name == null) {
            throw RuntimeException("invalid configuration value condition")
        }

        val nameCondition = name?.let { CONFIGURATION_VALUES.NAME.eq(it) } ?: CONFIGURATION_VALUES.NAME.isNull
        val entityCondition = id?.let { CONFIGURATION_VALUES.ENTITY.eq(it) } ?: CONFIGURATION_VALUES.ENTITY.isNull

        return nameCondition.and(entityCondition)
    }

    /** Reads the newest row of a scope, optionally capped at a version ("as of" semantics). */
    private fun latestRow(
        id: UUID?,
        name: String?,
        version: Int? = null,
    ): ConfigurationValuesRecord? =
        dsl
            .selectFrom(CONFIGURATION_VALUES)
            .where(
                version?.let { scopeCondition(id, name).and(CONFIGURATION_VALUES.VERSION.le(it)) }
                    ?: scopeCondition(id, name),
            ).orderBy(CONFIGURATION_VALUES.VERSION.desc())
            .limit(1)
            .fetchOne()

    private fun ConfigurationValuesRecord.toVersion() = Version(version!!, timestamp!!.toInstant())

    /**
     * Serializes version allocation per (entity, name) scope, matching the version sequence
     * granularity. pg_advisory_xact_lock releases at commit and stacks reentrantly within a
     * transaction.
     */
    private fun acquireScopeLock(
        entityId: EntityId?,
        name: String?,
    ) {
        check(TransactionSynchronizationManager.isActualTransactionActive()) {
            "configuration value writes require an active transaction"
        }
        val key = entityId?.let { "entity:${it.uuid}:${name ?: ""}" } ?: "global:$name"
        dsl.fetchOne("select pg_advisory_xact_lock(hashtextextended(?, 0))", key)
    }
}
