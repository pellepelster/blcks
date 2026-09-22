package de.solidblocks.cloud.model.domains

import de.solidblocks.base.RandomSecrets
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
 * A domain is owned by a tenant. A tenant registers a name once (`idx_domains_name_tenant`), and a
 * name is verified for one tenant at most (`idx_domains_name_verified`, partial over the verified
 * rows), so a name is claimed once, but only by proof: pending rows of several tenants coexist.
 * Names are immutable and there is no update path.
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
     * Registers [name] for [tenant] as a pending domain, or answers null when the tenant already
     * holds it. Another tenant's row is no bar here: whether that tenant has verified the name is
     * the caller's question, and the partial index decides it on [verify].
     *
     * Null is the race the caller's own check cannot close: `idx_domains_name_tenant` is only
     * consulted on the insert. The conflict is taken on that index alone, so a `resource_id`
     * collision still raises - a repeated resource id is a broken generator, not a name a tenant
     * may be told about.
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
        verificationToken: String = newVerificationToken(),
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
                    DOMAINS.VERIFICATION_TOKEN,
                    DOMAINS.CREATED,
                ).values(id.uuid, name, resourceId.id, tenant.uuid, verificationToken, modelNow())
                .onConflict(DOMAINS.NAME, DOMAINS.TENANT)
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
     * Marks the domain verified, now. The write is guarded by `idx_domains_name_verified`: when
     * another tenant verified the same name first, the update is rejected with a
     * [org.springframework.dao.DuplicateKeyException], and this transaction is done for - so a
     * caller catches it outside its own transaction. Answers the domain as it is afterwards, or
     * null when [id] is not visible. A domain that is already verified is left as it is.
     */
    @Transactional
    fun verify(
        id: DomainId,
        permissions: ResourcePermissions,
    ): DomainEntity? {
        get(id, permissions) ?: return null

        val now = modelNow()
        dsl
            .update(DOMAINS)
            .set(DOMAINS.VERIFIED, now)
            .set(DOMAINS.UPDATED, now)
            .where(DOMAINS.ID.eq(id.uuid).and(DOMAINS.VERIFIED.isNull))
            .execute()

        return get(id, permissions)
    }

    /**
     * Deletes the domain outright, which is what gives its name back: a verified domain claims a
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

    /**
     * The domain of that name, preferring the verified one: a name is verified for one tenant at
     * most, but pending for any number, so with permissions over several tenants the verified row
     * is the one the name means. Null when the name is pending in more than one visible tenant.
     */
    override fun get(
        name: DomainName,
        permissions: ResourcePermissions,
    ): DomainEntity? {
        val domains = list(permissions, DOMAINS.NAME.eq(name.name))
        return domains.firstOrNull { it.isVerified } ?: domains.singleOrNull()
    }

    override fun get(
        id: DomainId,
        permissions: ResourcePermissions,
    ) = list(permissions, DOMAINS.ID.eq(id.uuid)).singleOrNull()

    /**
     * Whether a tenant other than [tenant] holds [name] verified. Ignores permissions, because
     * that claim is global and a caller has to learn of it even when the owning tenant is not
     * visible. A pending row elsewhere is not a claim and is not reported.
     */
    fun isVerifiedElsewhere(
        name: DomainName,
        tenant: TenantId,
    ): Boolean =
        dsl.fetchExists(
            DOMAINS,
            DOMAINS.NAME
                .eq(name.name)
                .and(DOMAINS.VERIFIED.isNotNull)
                .and(DOMAINS.TENANT.ne(tenant.uuid)),
        )

    companion object {
        /**
         * A total order over the domains: by name, then by tenant, because a pending name is
         * held by any number of tenants, and each holds it once.
         */
        private val ORDER = listOf(DOMAINS.NAME.asc(), DOMAINS.TENANT.asc())

        /**
         * 32 hex characters from a strong source: what a tenant publishes in the verification
         * TXT record, and what a guess must not reach.
         */
        fun newVerificationToken(): String = RandomSecrets.hexKey(16)
    }
}
