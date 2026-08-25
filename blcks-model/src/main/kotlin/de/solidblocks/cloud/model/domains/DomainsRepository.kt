package de.solidblocks.cloud.model.domains

import de.solidblocks.base.entities.DomainId
import de.solidblocks.base.entities.DomainName
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.TenantId
import de.solidblocks.cloud.model.BaseNamedRepository
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.ModelConstants.newResourceId
import de.solidblocks.cloud.model.db.tables.references.DOMAINS
import de.solidblocks.cloud.model.db.tables.references.SERVICES
import de.solidblocks.cloud.model.db.tables.references.TENANTS
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.status.EntityHealthRepository
import de.solidblocks.cloud.model.status.EntityStatusRepository
import org.jooq.Condition
import org.jooq.DSLContext
import org.jooq.impl.DSL
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional

/**
 * Domains are owned by a tenant, but their names are globally unique across all
 * tenants (idx_domains_name), so a name can only ever be claimed once. Names are
 * immutable - there is deliberately no update path.
 */
@Repository
class DomainsRepository(
    dsl: DSLContext,
    val entityHealthRepository: EntityHealthRepository,
    val entityStatusRepository: EntityStatusRepository,
) : BaseNamedRepository<DomainEntity, DomainId, DomainName>(dsl) {
    @Transactional
    fun create(
        tenant: TenantId,
        name: String,
        permissions: ResourcePermissions,
    ): DomainEntity {
        DomainName.requireValidDomain(name)

        val id = DomainId(newId())

        dsl
            .insertInto(DOMAINS)
            .columns(
                DOMAINS.ID,
                DOMAINS.NAME,
                DOMAINS.RESOURCE_ID,
                DOMAINS.TENANT,
                DOMAINS.CREATED,
            ).values(id.uuid, name, newResourceId(), tenant.uuid, modelNow())
            .execute()

        return checkNotNull(get(id, permissions)) {
            "created domain ${id.uuid} is not visible with the given permissions"
        }
    }

    override fun list(
        permissions: ResourcePermissions,
        filter: Condition?,
        limit: Int?,
    ) = dsl
        .selectFrom(
            DOMAINS
                .leftJoin(TENANTS)
                .on(DOMAINS.TENANT.eq(TENANTS.ID))
                .leftJoin(entityHealthRepository.latestPerEntity)
                .on(DOMAINS.ID.eq(entityHealthRepository.latestPerEntityKey()))
                .leftJoin(entityStatusRepository.latestPerEntity)
                .on(DOMAINS.ID.eq(entityStatusRepository.latestPerEntityKey())),
        ).where(
            DSL
                .noCondition()
                .and(filter)
                .and(createPermissionConditions(permissions.permissions, tenants = TENANTS)),
        ).orderBy(DOMAINS.NAME.asc())
        .apply { limit?.let { this.limit(it) } }
        .fetch()
        .map { it.toDomainEntity(entityHealthRepository, entityStatusRepository) }

    fun list(
        tenant: TenantId,
        permissions: ResourcePermissions,
    ) = list(permissions, TENANTS.ID.eq(tenant.uuid))

    fun list(
        service: ServiceId,
        permissions: ResourcePermissions,
    ) = list(permissions, DOMAINS.SERVICE.eq(service.uuid))

    /**
     * Points the domain at [service] (or disconnects it when null). The single
     * `service` column is what guarantees a domain never serves two services, and
     * `fk_domains_service_tenant` that the service is the domain's own tenant's - checked
     * here first so the refusal says why. Returns the updated domain, or null when [id]
     * is not visible.
     */
    @Transactional
    fun assignService(
        id: DomainId,
        service: ServiceId?,
        permissions: ResourcePermissions,
    ): DomainEntity? {
        val domain = get(id, permissions) ?: return null

        if (service != null) {
            check(
                dsl.fetchExists(
                    SERVICES,
                    SERVICES.ID
                        .eq(service.uuid)
                        .and(SERVICES.TENANT.eq(domain.tenant.id.uuid))
                        .and(SERVICES.DELETED.isNull),
                ),
            ) {
                "${domain.logText()} can only serve an existing non-deleted service of its own tenant"
            }
        }

        dsl
            .update(DOMAINS)
            .set(DOMAINS.SERVICE, service?.uuid)
            .set(DOMAINS.UPDATED, modelNow())
            .where(DOMAINS.ID.eq(id.uuid))
            .execute()

        return get(id, permissions)
    }

    // Domain names are globally unique (idx_domains_name), so singleOrNull never
    // sees ambiguity.
    override fun get(
        name: DomainName,
        permissions: ResourcePermissions,
    ) = list(permissions, DOMAINS.NAME.eq(name.name)).singleOrNull()

    override fun get(
        id: DomainId,
        permissions: ResourcePermissions,
    ) = list(permissions, DOMAINS.ID.eq(id.uuid)).singleOrNull()

    /**
     * Whether any tenant already claimed [name]. Deliberately ignores permissions:
     * uniqueness is global, so a caller must be able to learn a name is taken even
     * when the owning tenant is outside their visibility.
     */
    fun existsAnywhere(name: DomainName): Boolean = dsl.fetchExists(DOMAINS, DOMAINS.NAME.eq(name.name))
}
