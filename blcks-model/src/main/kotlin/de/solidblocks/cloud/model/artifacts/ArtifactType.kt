package de.solidblocks.cloud.model.artifacts

import de.solidblocks.base.entities.EntityId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.cloud.model.db.tables.records.ArtifactsRecord
import de.solidblocks.cloud.model.db.tables.references.ARTIFACTS
import org.jooq.Record
import org.jooq.TableField
import java.util.UUID

/**
 * The kinds of file the platform stores for an entity, in the shape
 * [de.solidblocks.cloud.model.secrets.SecretType] uses for secrets: [artifactName] and the
 * scope column together address an artifact, and [scopeId] types the owning entity so a
 * caller cannot hand a service id to a deployment scoped type.
 *
 * [retainsHistory] decides what happens to the previous generation when a new one is
 * uploaded: a type that retains it keeps every generation (and every deployment pinning
 * one), a type that does not keeps only the newest.
 */
sealed class ArtifactType<ID : EntityId>(
    val artifactName: String,
    val retainsHistory: Boolean,
    val tableField: TableField<ArtifactsRecord, UUID?>,
    internal val scopeId: (UUID) -> ID,
) {
    /** The jar a java-spring service runs; generations are kept so a deployment can pin one. */
    data object JavaSpringJar :
        ArtifactType<ServiceId>("application-jar", true, ARTIFACTS.SERVICE, ::ServiceId)

    companion object {
        // Lazy for the same reason SecretType.all is: initializing a data object runs this
        // class's static init, which must not capture a not-yet-constructed sibling as null.
        val all: List<ArtifactType<*>> by lazy { listOf(JavaSpringJar) }

        fun byName(name: String): ArtifactType<*>? = all.singleOrNull { it.artifactName == name }

        /**
         * [byName] narrowed to the types a service owns - the only ones the service artifact
         * endpoints can address. The cast is guarded by the scope column the type declares,
         * which is what its type parameter is derived from.
         */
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
