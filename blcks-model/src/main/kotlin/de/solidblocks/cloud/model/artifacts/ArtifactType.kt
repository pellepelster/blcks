package de.solidblocks.cloud.model.artifacts

import de.solidblocks.base.entities.EntityId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.cloud.model.db.tables.records.ArtifactsRecord
import de.solidblocks.cloud.model.db.tables.references.ARTIFACTS
import org.jooq.Record
import org.jooq.TableField
import java.util.UUID

sealed class ArtifactType<ID : EntityId>(
    val artifactName: String,
    val retainsHistory: Boolean,
    val tableField: TableField<ArtifactsRecord, UUID?>,
    internal val scopeId: (UUID) -> ID,
) {
    data object JavaSpringJar :
        ArtifactType<ServiceId>("application-jar", true, ARTIFACTS.SERVICE, ::ServiceId)

    companion object {
        val all: List<ArtifactType<*>> by lazy { listOf(JavaSpringJar) }

        fun byName(name: String): ArtifactType<*>? = all.singleOrNull { it.artifactName == name }

        @Suppress("UNCHECKED_CAST")
        fun serviceScoped(name: String): ArtifactType<ServiceId>? =
            byName(name)?.takeIf { it.tableField == ARTIFACTS.SERVICE } as ArtifactType<ServiceId>?

        fun fromRecord(record: Record): ArtifactType<*> {
            val name = record.get(ARTIFACTS.NAME)

            return all.singleOrNull {
                it.artifactName == name && record.get(it.tableField) != null
            } ?: throw IllegalArgumentException("unknown or not unique artifact name '$name'")
        }
    }
}
