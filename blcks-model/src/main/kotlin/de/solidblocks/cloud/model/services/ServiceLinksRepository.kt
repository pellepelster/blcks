package de.solidblocks.cloud.model.services

import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.TenantId
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.db.tables.references.SERVICE_LINKS
import org.jooq.DSLContext
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional

/**
 * Which services a service's configuration version links to.
 *
 * The link itself lives in the configuration document, where the editor wrote it; these rows carry
 * the same fact in columns so a foreign key can hold it - which is what stops a linked service
 * being deleted, and what keeps a link inside one tenant. `ServiceService` writes the document and
 * these rows in one transaction, so they cannot drift.
 *
 * Rows are never updated: a configuration version is immutable, so its links are too.
 */
@Repository
class ServiceLinksRepository(
    private val dsl: DSLContext,
) {
    /** Records that [version] of [service] links to [targets]; a version with none links none. */
    @Transactional
    fun link(
        service: ServiceId,
        tenant: TenantId,
        version: Int,
        targets: Collection<ServiceId>,
    ) {
        if (targets.isEmpty()) return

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

    /** The services [version] of [service] links to, empty when it links none. */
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

    /**
     * Whether a configuration version of some service still links to [target]; deleting one that
     * is linked is refused, because the linking service would start without what it was configured
     * with.
     */
    fun isReferenced(target: ServiceId) = dsl.fetchExists(SERVICE_LINKS, SERVICE_LINKS.TARGET.eq(target.uuid))
}
