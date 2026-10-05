package de.solidblocks.cloud.model.services

import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.TenantId
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.db.tables.references.SERVICE_LINKS
import org.jooq.DSLContext
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional

@Repository
class ServiceLinksRepository(
    private val dsl: DSLContext,
    private val services: ServicesRepository,
) {
    @Transactional
    fun link(
        service: ServiceId,
        tenant: TenantId,
        version: Int,
        targets: Collection<ServiceId>,
    ) {
        if (targets.isEmpty()) return

        val current = services.lockCurrent(targets)
        val gone = targets.filter { it !in current }
        check(gone.isEmpty()) { "cannot link to deleted or unknown services ${gone.map { it.uuid }}" }

        val now = modelNow()
        dsl
            .batch(
                targets.distinct().map {
                    dsl
                        .insertInto(SERVICE_LINKS)
                        .columns(
                            SERVICE_LINKS.SERVICE,
                            SERVICE_LINKS.VERSION,
                            SERVICE_LINKS.TARGET,
                            SERVICE_LINKS.TENANT,
                            SERVICE_LINKS.CREATED,
                        ).values(service.uuid, version, it.uuid, tenant.uuid, now)
                        .onConflictDoNothing()
                },
            ).execute()
    }

    fun targets(
        service: ServiceId,
        version: Int,
    ): List<ServiceId> =
        dsl
            .select(SERVICE_LINKS.TARGET)
            .from(SERVICE_LINKS)
            .where(SERVICE_LINKS.SERVICE.eq(service.uuid).and(SERVICE_LINKS.VERSION.eq(version)))
            .fetch()
            .mapNotNull { it.value1()?.let(::ServiceId) }

    fun isReferenced(target: ServiceId) = dsl.fetchExists(SERVICE_LINKS, SERVICE_LINKS.TARGET.eq(target.uuid))
}
