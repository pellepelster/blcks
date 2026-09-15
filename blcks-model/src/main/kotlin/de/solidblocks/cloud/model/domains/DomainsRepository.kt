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
import de.solidblocks.cloud.model.Page
import de.solidblocks.cloud.model.db.tables.references.DOMAINS
import de.solidblocks.cloud.model.db.tables.references.ENTITY_HEALTH
import de.solidblocks.cloud.model.db.tables.references.ENTITY_STATUS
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
 * A domain is owned by a tenant, but its name is unique across all tenants (idx_domains_name), so a
 * name is claimed once. Names are immutable and there is no update path.
 *
 * The assignment - the service and environment it is served on - lives in `service_domains`, whose
 * primary key is the domain alone. That table is the domain's own row, so it is read and written
 * here.
 */
@Repository
class DomainsRepository(
    dsl: DSLContext,
    val entityHealthRepository: EntityHealthRepository,
    val entityStatusRepository: EntityStatusRepository,
    private val services: ServicesRepository,
) : BaseNamedRepository<DomainEntity, DomainId, DomainName>(dsl) {
    /**
     * Claims [name] for [tenant], or answers null when another tenant already holds it.
     *
     * Null is the race the caller's own check cannot close: `idx_domains_name` is what makes a name
     * claimed once, and it is only consulted on the insert. The conflict is taken on that index
     * alone, so a `resource_id` collision still raises - a repeated resource id is a broken
     * generator, not a name a tenant may be told about.
     *
     * Doing nothing rather than catching the rejection keeps this usable inside a caller's
     * transaction: a rejected insert would leave that transaction rollback-only, so the caller
     * could not answer from it.
     */
    @Transactional
    fun create(
        tenant: TenantId,
        name: String,
        permissions: ResourcePermissions,
        resourceId: DomainResourceId = DomainResourceId(newResourceId()),
    ): DomainEntity? {
        DomainName.requireValidDomain(name)

        val id = DomainId(newId())

        val inserted =
            dsl
                .insertInto(DOMAINS)
                .columns(
                    DOMAINS.ID,
                    DOMAINS.NAME,
                    DOMAINS.RESOURCE_ID,
                    DOMAINS.TENANT,
                    DOMAINS.CREATED,
                ).values(id.uuid, name, resourceId.id, tenant.uuid, modelNow())
                .onConflict(DOMAINS.NAME)
                .doNothing()
                .execute()

        if (inserted == 0) return null

        return checkNotNull(get(id, permissions)) {
            "created domain ${id.uuid} is not visible with the given permissions"
        }
    }

    private fun joins() =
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
            .on(DSL.trueCondition())

    private fun where(
        permissions: ResourcePermissions,
        filter: Condition?,
    ) = DSL
        .noCondition()
        .and(filter)
        .and(createPermissionConditions(permissions.permissions, tenants = TENANTS))

    override fun list(
        permissions: ResourcePermissions,
        filter: Condition?,
        limit: Int?,
    ) = dsl
        .selectFrom(joins())
        .where(where(permissions, filter))
        .orderBy(ORDER)
        .apply { limit?.let { this.limit(it) } }
        .fetch()
        .map { it.toDomainEntity(entityHealthRepository, entityStatusRepository) }

    /** One page of the domains of [tenant], by name, in the order [ORDER] fixes. */
    fun page(
        tenant: TenantId,
        permissions: ResourcePermissions,
        page: Int,
        pageSize: Int,
    ): Page<DomainEntity> {
        val where = where(permissions, DOMAINS.TENANT.eq(tenant.uuid))

        return pageOf(
            page,
            pageSize,
            count = { dsl.fetchCount(joins(), where) },
            window = { limit, offset ->
                dsl
                    .selectFrom(joins())
                    .where(where)
                    .orderBy(ORDER)
                    .limit(limit)
                    .offset(offset)
                    .fetch()
                    .map { it.toDomainEntity(entityHealthRepository, entityStatusRepository) }
            },
        )
    }

    fun list(
        tenant: TenantId,
        permissions: ResourcePermissions,
    ) = list(permissions, DOMAINS.TENANT.eq(tenant.uuid))

    fun list(
        service: ServiceId,
        permissions: ResourcePermissions,
    ) = list(permissions, SERVICE_DOMAINS.SERVICE.eq(service.uuid))

    /**
     * Every assigned domain the permissions reach, across all tenants. One read for the proxy
     * configuration, which indexes them by service rather than reading them per service.
     */
    fun listAssigned(permissions: ResourcePermissions) = list(permissions, SERVICE_DOMAINS.SERVICE.isNotNull)

    fun list(
        service: ServiceId,
        environment: EnvironmentId,
        permissions: ResourcePermissions,
    ) = list(
        permissions,
        SERVICE_DOMAINS.SERVICE.eq(service.uuid).and(SERVICE_DOMAINS.ENVIRONMENT.eq(environment.uuid)),
    )

    /**
     * Assigns the domain to [service] in [environment], replacing any assignment it has. The primary
     * key on `domain` keeps a domain from serving two services, and the three composite foreign
     * keys keep all three rows in the domain's tenant; both are checked here first, so the refusal
     * says why. Returns the updated domain, or null when [id] is not visible.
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

    /**
     * Deletes the domain outright, which is what gives its name back: `idx_domains_name` claims a
     * name once, so a soft delete would keep a mistyped domain claimed for every tenant forever. A
     * domain owns no provisioned infrastructure, so nothing has to be destroyed before the row
     * goes.
     *
     * Refuses while a service serves it, and answers with the assignment so the caller can name
     * what blocks the delete. `fk_service_domains_domain_tenant` cascades, so without the refusal
     * the assignment would be removed under a running service rather than the delete failing.
     *
     * The `FOR UPDATE` is what makes the check hold: an [assign] inserting into `service_domains`
     * takes the foreign key's `FOR KEY SHARE` lock on this same row, so it either waits here or is
     * already visible to the check below. Without it an assignment fits between the check and the
     * delete.
     */
    @Transactional
    fun delete(
        id: DomainId,
        permissions: ResourcePermissions,
    ): DomainDeleteResult {
        // through get, so a domain outside these permissions is not deleted by naming its id
        get(id, permissions) ?: return DomainDeleteResult.NotFound

        dsl
            .selectFrom(DOMAINS)
            .where(DOMAINS.ID.eq(id.uuid))
            .forUpdate()
            .fetchOne() ?: return DomainDeleteResult.NotFound

        // re-read under the lock: the assignment the refusal names is the one that blocks it
        val domain = get(id, permissions) ?: return DomainDeleteResult.NotFound
        domain.assignment?.let { return DomainDeleteResult.Assigned(it) }

        // no foreign key reaches these two, so the rows are removed by what they key on, the way
        // TenantPurgeRepository does it
        dsl.deleteFrom(ENTITY_STATUS).where(ENTITY_STATUS.ENTITY.eq(id.uuid)).execute()
        dsl.deleteFrom(ENTITY_HEALTH).where(ENTITY_HEALTH.ENTITY.eq(id.uuid)).execute()

        return if (dsl.deleteFrom(DOMAINS).where(DOMAINS.ID.eq(id.uuid)).execute() == 1) {
            DomainDeleteResult.Deleted
        } else {
            DomainDeleteResult.NotFound
        }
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
     * Whether any tenant already claimed [name]. Ignores permissions, because uniqueness is global
     * and a caller has to learn a name is taken even when the owning tenant is not visible.
     */
    fun existsAnywhere(name: DomainName): Boolean = dsl.fetchExists(DOMAINS, DOMAINS.NAME.eq(name.name))

    companion object {
        /**
         * A total order over the domains, by name. A domain name is unique across the
         * installation, so ordering by it alone is already total.
         */
        private val ORDER = listOf(DOMAINS.NAME.asc())
    }
}
