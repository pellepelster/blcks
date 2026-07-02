package de.solidblocks.cloud.model.configuration

import com.fasterxml.jackson.core.type.TypeReference
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.db.tables.references.CONFIGURATION_VALUES
import de.solidblocks.cloud.model.entities.EntityId
import de.solidblocks.cloud.model.utils.blcksObjectMapper
import org.jooq.Condition
import org.jooq.DSLContext
import org.jooq.impl.DSL
import org.jooq.impl.DSL.max
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionSynchronizationManager
import java.time.Instant
import java.time.OffsetDateTime
import java.util.UUID

@Repository
class ConfigurationRepository(
    val dsl: DSLContext,
) {
    fun latestVersion(
        name: String,
        id: EntityId? = null,
    ) = versionInternal(condition1(id?.uuid, name))

    fun latestVersion(id: EntityId) = versionInternal(condition1(id.uuid, null))

    fun version(
        id: EntityId,
        version: Int?,
    ) = versionInternal(condition1(id.uuid, null), version)

    fun configurationValue(
        name: String?,
        id: EntityId? = null,
        version: Int? = null,
    ) = configurationValueInternal(condition2(id?.uuid, name), version).firstOrNull()

    fun configurationValue(name: String) = configurationValueInternal(condition2(null, name)).firstOrNull()

    fun latestMap(name: String) = configurationValue(name)?.children?.associate { it.name!! to it.toMapValue() }

    fun latestMap(
        name: String,
        id: EntityId? = null,
    ) = configurationValue(name, id)?.children?.associate { it.name!! to it.toMapValue() }

    /** Reconstructs a configuration node into a scalar leaf or, when it has children, a nested map. */
    private fun ConfigurationValue.toMapValue(): Any? =
        if (children.isEmpty()) value else children.associate { it.name!! to it.toMapValue() }

    fun mapList(
        name: String,
        entity: EntityId? = null,
        version: Int? = null,
    ) = configurationValue(
        name,
        entity,
        version,
    )?.children?.map { it.children.associate { it.name!! to it.value } }

    fun mapList(name: String) = mapList(name, null)

    fun <T> typedList(
        name: String,
        clazz: Class<T>,
    ) = mapList(name)?.map {
        blcksObjectMapper().convertValue(it, clazz)
    }

    fun <T> typedList(
        name: String,
        id: EntityId,
        clazz: Class<T>,
        version: Int? = null,
    ) = mapList(name, id, version)?.map {
        blcksObjectMapper().convertValue(it, clazz)
    }

    fun latestValue(
        name: String,
        id: EntityId? = null,
    ) = configurationValue(name, id)?.value

    fun latestValue(id: EntityId) = configurationValue(null, id)?.value

    fun hasValue(
        name: String,
        id: EntityId? = null,
    ) = configurationValue(name, id) != null

    fun hasValue(id: EntityId) = configurationValue(null, id) != null

    @Transactional
    fun setValue(
        id: EntityId,
        name: String,
        value: String,
    ) {
        setConfigurationValueInternal(
            id,
            null,
            name,
            value,
            modelNow(),
        )
    }

    @Transactional
    fun setValue(
        name: String,
        value: String? = null,
    ) {
        setConfigurationValueInternal(null, null, name, value, modelNow())
    }

    @Transactional
    fun setValue(
        name: String,
        id: EntityId,
        value: String? = null,
    ) {
        setConfigurationValueInternal(id, null, name, value, modelNow())
    }

    @Transactional
    fun setValue(
        id: EntityId,
        value: String? = null,
    ) {
        setConfigurationValueInternal(id, null, null, value, modelNow())
    }

    @Transactional
    fun setValue(
        name: String,
        values: List<Map<String, String>>,
    ) {
        setValue(name, null, values)
    }

    @Transactional
    fun setTypedValue(
        name: String,
        values: List<Any>,
    ) {
        setValue(
            name,
            null,
            values.map {
                blcksObjectMapper().convertValue(it, object : TypeReference<Map<String, String>>() {})
            },
        )
    }

    @Transactional
    fun setTypedValue(
        name: String,
        id: EntityId,
        values: List<Any>,
    ) {
        setValue(
            name,
            id,
            values.map {
                blcksObjectMapper().convertValue(it, object : TypeReference<Map<String, String>>() {})
            },
        )
    }

    @Transactional
    fun setValue(
        name: String,
        id: EntityId?,
        values: List<Map<String, String>>,
    ) {
        acquireScopeLock(id, name)

        val version = (latestVersion(name, id)?.version ?: -1) + 1
        val now = modelNow()

        val parent = setConfigurationValueInternal(id, null, name, null, now, version)

        values.forEach {
            val listParent = setConfigurationValueInternal(id, parent, null, null, now, version)

            it.forEach {
                setConfigurationValueInternal(id, listParent, it.key, it.value, now, version)
            }
        }
    }

    @Transactional
    fun setValue(
        name: String,
        values: Map<String, Any>,
    ) = setValue(name, null, values)

    @Transactional
    fun setValue(
        name: String,
        id: EntityId?,
        values: Map<String, Any>,
    ) {
        val now = modelNow()
        val parent = setConfigurationValueInternal(id, null, name, null, now)

        writeMap(id, parent, values, now)
    }

    /** Stores a (possibly nested) map: scalar entries become leaf rows, sub-maps recurse under a parent row. */
    private fun writeMap(
        id: EntityId?,
        parent: UUID,
        values: Map<String, Any>,
        now: OffsetDateTime,
    ) {
        values.forEach { (key, value) ->
            if (value is Map<*, *>) {
                @Suppress("UNCHECKED_CAST")
                writeMap(id, setConfigurationValueInternal(id, parent, key, null, now), value as Map<String, Any>, now)
            } else {
                setConfigurationValueInternal(id, parent, key, value.toString(), now)
            }
        }
    }

    private fun condition1(
        id: UUID?,
        name: String?,
    ): Condition {
        if (id == null && name == null) {
            throw RuntimeException("invalid configuration value condition")
        }

        if (id != null) {
            return CONFIGURATION_VALUES.NAME
                .eq(name)
                .and(CONFIGURATION_VALUES.ENTITY.eq(id))
                .or(CONFIGURATION_VALUES.NAME.isNull.and(CONFIGURATION_VALUES.ENTITY.eq(id)))
        } else {
            return CONFIGURATION_VALUES.NAME.eq(name)
        }
    }

    private fun condition2(
        id: UUID?,
        name: String?,
    ): Condition {
        if (id == null && name == null) {
            throw RuntimeException("invalid configuration value condition")
        }

        var condition = DSL.noCondition()

        if (name != null) {
            condition = CONFIGURATION_VALUES.NAME.eq(name)
        }

        if (id == null) {
            condition = condition.and(CONFIGURATION_VALUES.ENTITY.isNull)
        } else {
            condition = condition.and(CONFIGURATION_VALUES.ENTITY.eq(id))
        }

        return condition
    }

    data class Version(
        val version: Int,
        val timestamp: Instant,
    )

    fun listVersions(
        name: String,
        id: EntityId,
    ): List<Version> =
        dsl
            .select(
                CONFIGURATION_VALUES.VERSION,
                max(CONFIGURATION_VALUES.TIMESTAMP).`as`(CONFIGURATION_VALUES.TIMESTAMP),
            ).from(CONFIGURATION_VALUES)
            .where(CONFIGURATION_VALUES.NAME.eq(name).and(CONFIGURATION_VALUES.ENTITY.eq(id.uuid)))
            .groupBy(CONFIGURATION_VALUES.VERSION)
            .orderBy(CONFIGURATION_VALUES.VERSION.asc())
            .fetch()
            .map {
                Version(
                    it.get(CONFIGURATION_VALUES.VERSION)!!,
                    it.get(CONFIGURATION_VALUES.TIMESTAMP)!!.toInstant(),
                )
            }

    private fun versionInternal(
        condition: Condition,
        version: Int? = null,
    ) = dsl
        .select(
            max(CONFIGURATION_VALUES.VERSION).`as`(CONFIGURATION_VALUES.VERSION),
            max(CONFIGURATION_VALUES.TIMESTAMP).`as`(CONFIGURATION_VALUES.TIMESTAMP),
        ).from(CONFIGURATION_VALUES)
        .where(version?.let { condition.and(CONFIGURATION_VALUES.VERSION.eq(it)) } ?: condition)
        .fetch()
        .map {
            if (it.get(CONFIGURATION_VALUES.VERSION) == null) {
                null
            } else {
                Version(
                    it.get(CONFIGURATION_VALUES.VERSION)!!,
                    it.get(CONFIGURATION_VALUES.TIMESTAMP)!!.toInstant(),
                )
            }
        }.filterNotNull()
        .singleOrNull()

    /**
     * Serializes version allocation per scope: all writers of an entity share one lock
     * ([condition1] mixes named and unnamed rows of an entity), global values lock per name.
     * pg_advisory_xact_lock releases at commit and stacks reentrantly within a transaction.
     */
    private fun acquireScopeLock(
        entityId: EntityId?,
        name: String?,
    ) {
        check(TransactionSynchronizationManager.isActualTransactionActive()) {
            "configuration value writes require an active transaction"
        }
        val key = entityId?.let { "entity:${it.uuid}" } ?: "global:$name"
        dsl.fetchOne("select pg_advisory_xact_lock(hashtextextended(?, 0))", key)
    }

    private fun setConfigurationValueInternal(
        entityId: EntityId?,
        parent: UUID?,
        name: String?,
        value: String?,
        timestamp: OffsetDateTime,
        version: Int? = null,
    ): UUID {
        val id = newId()

        // Root rows allocate the next version themselves; serialize against concurrent
        // allocators before reading the current maximum. Child rows (parent != null) are
        // already covered by the root lock and must not take per-key locks — acquiring
        // them in map-iteration order could deadlock two concurrent global map writers.
        if (version == null && parent == null) {
            acquireScopeLock(entityId, name)
        }

        val latestVersion = version ?: versionInternal(condition1(entityId?.uuid, name))?.version ?: -1
        val nextVersion = version ?: (latestVersion + 1)

        dsl
            .insertInto(CONFIGURATION_VALUES)
            .columns(
                CONFIGURATION_VALUES.ID,
                CONFIGURATION_VALUES.ENTITY,
                CONFIGURATION_VALUES.PARENT,
                CONFIGURATION_VALUES.NAME,
                CONFIGURATION_VALUES.CONFIG_VALUE,
                CONFIGURATION_VALUES.VERSION,
                CONFIGURATION_VALUES.TIMESTAMP,
            ).values(
                id,
                entityId?.uuid,
                parent,
                name,
                value,
                nextVersion,
                timestamp,
            ).execute()

        return id
    }

    private fun configurationValueInternal(
        condition: Condition,
        version: Int? = null,
    ): List<ConfigurationValue> {
        val versions =
            dsl
                .select(
                    CONFIGURATION_VALUES.ENTITY,
                    CONFIGURATION_VALUES.PARENT,
                    CONFIGURATION_VALUES.NAME,
                    max(CONFIGURATION_VALUES.VERSION).`as`(CONFIGURATION_VALUES.VERSION),
                ).from(CONFIGURATION_VALUES)
                .where(version?.let { condition.and(CONFIGURATION_VALUES.VERSION.le(it)) } ?: condition)
                .groupBy(CONFIGURATION_VALUES.ENTITY, CONFIGURATION_VALUES.PARENT, CONFIGURATION_VALUES.NAME)
                .asTable("versions")

        val latest =
            dsl
                .select(
                    CONFIGURATION_VALUES.ID,
                    CONFIGURATION_VALUES.NAME,
                    CONFIGURATION_VALUES.CONFIG_VALUE,
                    CONFIGURATION_VALUES.VERSION,
                    CONFIGURATION_VALUES.PARENT,
                ).from(
                    CONFIGURATION_VALUES.rightJoin(versions).on(
                        CONFIGURATION_VALUES.NAME.isNull
                            .or(
                                CONFIGURATION_VALUES.NAME.eq(
                                    versions.field(
                                        CONFIGURATION_VALUES.NAME,
                                    ),
                                ),
                            ).and(
                                CONFIGURATION_VALUES.ENTITY.isNull.or(
                                    CONFIGURATION_VALUES.ENTITY.eq(
                                        versions.field(
                                            CONFIGURATION_VALUES.ENTITY,
                                        ),
                                    ),
                                ),
                            ).and(CONFIGURATION_VALUES.VERSION.eq(versions.field(CONFIGURATION_VALUES.VERSION))),
                    ),
                ).where(condition)
                .orderBy(CONFIGURATION_VALUES.NAME.desc())

        val values = latest.fetch()

        return values
            .map {
                ConfigurationValue(
                    it.get(CONFIGURATION_VALUES.NAME),
                    it.get(CONFIGURATION_VALUES.CONFIG_VALUE),
                    configurationValueInternal(CONFIGURATION_VALUES.PARENT.eq(it.get(CONFIGURATION_VALUES.ID)!!)),
                    it.get(CONFIGURATION_VALUES.VERSION)!!,
                )
            }
    }
}
