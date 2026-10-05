package de.solidblocks.cloud.model.services

import de.solidblocks.base.entities.ArtifactId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.db.tables.references.SERVICE_ARTIFACTS
import org.jooq.DSLContext
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional

@Repository
class ServiceArtifactsRepository(
    private val dsl: DSLContext,
) {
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
