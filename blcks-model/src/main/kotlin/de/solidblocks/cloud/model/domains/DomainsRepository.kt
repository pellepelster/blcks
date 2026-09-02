package de.solidblocks.cloud.model.domains

import de.solidblocks.base.entities.DomainId
import de.solidblocks.base.entities.DomainName
import de.solidblocks.base.entities.DomainResourceId
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.TenantId
import de.solidblocks.cloud.model.BaseNamedRepository
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.ModelConstants.newResourceId
import de.solidblocks.cloud.model.db.tables.references.DOMAINS
import de.solidblocks.cloud.model.db.tables.references.ENVIRONMENTS
import de.solidblocks.cloud.model.db.tables.references.RESOURCE_GROUPS
import de.solidblocks.cloud.model.db.tables.references.SERVICES
import de.solidblocks.cloud.model.db.tables.references.SERVICE_DOMAINS
import de.solidblocks.cloud.model.db.tables.references.TENANTS
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.services.ServicesRepository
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
 *
 * A domain's assignment - the service and environment it is served on - lives in
 * `service_domains`, whose primary key is the domain alone. That table is the domain's
 * own row rather than an entity of its own, so it is read and written here.
 */
@Repository
class DomainsRepository(
    dsl: DSLContext,
    val entityHealthRepository: EntityHealthRepository,
    val entityStatusRepository: EntityStatusRepository,
    private val services: ServicesRepository,
) : BaseNamedRepository<DomainEntity, DomainId, DomainName>(dsl) {
    @Transactional
    fun create(
        tenant: TenantId,
        name: String,
        permissions: ResourcePermissions,
        resourceId: DomainResourceId = DomainResourceId(newResourceId()),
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
            ).values(id.uuid, name, resourceId.id, tenant.uuid, modelNow())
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
                // the assignment and everything its two references are built from; all left
                // joins, because an unassigned domain is the normal state
                .leftJoin(SERVICE_DOMAINS)
                .on(SERVICE_DOMAINS.DOMAIN.eq(DOMAINS.ID))
                .leftJoin(SERVICES)
                .on(SERVICES.ID.eq(SERVICE_DOMAINS.SERVICE))
                .leftJoin(RESOURCE_GROUPS)
                .on(RESOURCE_GROUPS.ID.eq(SERVICES.RESOURCE_GROUP))
                .leftJoin(ENVIRONMENTS)
                .on(ENVIRONMENTS.ID.eq(SERVICE_DOMAINS.ENVIRONMENT))
                .leftJoin(entityHealthRepository.latestPerEntity(DOMAINS.ID))
                .on(DSL.trueCondition())
                .leftJoin(entityStatusRepository.latestPerEntity(DOMAINS.ID))
                .on(DSL.trueCondition()),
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
    ) = list(permissions, DOMAINS.TENANT.eq(tenant.uuid))

    fun list(
        service: ServiceId,
        permissions: ResourcePermissions,
    ) = list(permissions, SERVICE_DOMAINS.SERVICE.eq(service.uuid))

    fun list(
        service: ServiceId,
        environment: EnvironmentId,
        permissions: ResourcePermissions,
    ) = list(
        permissions,
        SERVICE_DOMAINS.SERVICE.eq(service.uuid).and(SERVICE_DOMAINS.ENVIRONMENT.eq(environment.uuid)),
    )

    /**
     * Assigns the domain to [service] in [environment], replacing any assignment it has. The
     * primary key on `domain` is what guarantees a domain never serves two services, and the
     * three composite foreign keys that all three rows are the domain's own tenant's - checked
     * here first so the refusal says why. Returns the updated domain, or null when [id] is not
     * visible.
     */
    @Transactional
    fun assign(
        id: DomainId,
        service: ServiceId,
        environment: EnvironmentId,
        permissions: ResourcePermissions,
    ): DomainEntity? {
        val domain = get(id, permissions) ?: return null
        val tenant = domain.tenant.id

        // held open until commit, so the service cannot be deleted under the assignment
        check(services.lockCurrent(service, SERVICES.TENANT.eq(tenant.uuid))) {
            "${domain.logText()} can only serve an existing non-deleted service of its own tenant"
        }

        check(
            dsl.fetchExists(
                ENVIRONMENTS,
                ENVIRONMENTS.ID.eq(environment.uuid).and(ENVIRONMENTS.TENANT.eq(tenant.uuid)),
            ),
        ) {
            "${domain.logText()} can only be served in an environment of its own tenant"
        }

        dsl
            .insertInto(SERVICE_DOMAINS)
            .columns(
                SERVICE_DOMAINS.DOMAIN,
                SERVICE_DOMAINS.SERVICE,
                SERVICE_DOMAINS.ENVIRONMENT,
                SERVICE_DOMAINS.TENANT,
                SERVICE_DOMAINS.CREATED,
            ).values(id.uuid, service.uuid, environment.uuid, tenant.uuid, modelNow())
            .onConflict(SERVICE_DOMAINS.DOMAIN)
            .doUpdate()
            .set(SERVICE_DOMAINS.SERVICE, service.uuid)
            .set(SERVICE_DOMAINS.ENVIRONMENT, environment.uuid)
            .execute()

        dsl
            .update(DOMAINS)
            .set(DOMAINS.UPDATED, modelNow())
            .where(DOMAINS.ID.eq(id.uuid))
            .execute()

        return get(id, permissions)
    }

    /** Removes the domain's assignment, if it has one. Returns null when [id] is not visible. */
    @Transactional
    fun unassign(
        id: DomainId,
        permissions: ResourcePermissions,
    ): DomainEntity? {
        get(id, permissions) ?: return null

        dsl.deleteFrom(SERVICE_DOMAINS).where(SERVICE_DOMAINS.DOMAIN.eq(id.uuid)).execute()
        dsl
            .update(DOMAINS)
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
