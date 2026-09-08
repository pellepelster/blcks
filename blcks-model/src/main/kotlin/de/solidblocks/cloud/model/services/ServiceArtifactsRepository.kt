package de.solidblocks.cloud.model.services

import de.solidblocks.base.entities.ArtifactId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.db.tables.references.SERVICE_ARTIFACTS
import org.jooq.DSLContext
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional

/**
 * Which artifacts a service's configuration version references.
 *
 * The reference lives in the configuration document; these rows carry the same fact in columns, so
 * a foreign key can stop an artifact being deleted while a version names it. Nothing constrains a
 * value inside jsonb, so the duplication is the price. `ServiceService` writes both in one
 * transaction.
 *
 * Rows are never updated, because a configuration version is immutable.
 */
@Repository
class ServiceArtifactsRepository(
    private val dsl: DSLContext,
) {
    /** Records that [version] of [service] references [artifacts]; a version with none links none. */
    @Transactional
    fun link(
        service: ServiceId,
        version: Int,
        artifacts: Collection<ArtifactId>,
    ) {
        if (artifacts.isEmpty()) return

        val now = modelNow()
        dsl
            .batch(
                artifacts.distinct().map {
                    dsl
                        .insertInto(SERVICE_ARTIFACTS)
                        .columns(
                            SERVICE_ARTIFACTS.SERVICE,
                            SERVICE_ARTIFACTS.ARTIFACT,
                            SERVICE_ARTIFACTS.VERSION,
                            SERVICE_ARTIFACTS.CREATED,
                        ).values(service.uuid, it.uuid, version, now)
                        .onConflictDoNothing()
                },
            ).execute()
    }

    /** The artifacts [version] of [service] references, empty when it references none. */
    fun artifacts(
        service: ServiceId,
        version: Int,
    ): List<ArtifactId> =
        dsl
            .select(SERVICE_ARTIFACTS.ARTIFACT)
            .from(SERVICE_ARTIFACTS)
            .where(SERVICE_ARTIFACTS.SERVICE.eq(service.uuid).and(SERVICE_ARTIFACTS.VERSION.eq(version)))
            .fetch()
            .mapNotNull { it.value1()?.let(::ArtifactId) }
}
