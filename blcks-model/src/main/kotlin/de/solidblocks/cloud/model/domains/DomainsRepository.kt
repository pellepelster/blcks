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

    fun listAssigned(permissions: ResourcePermissions) = list(permissions, SERVICE_DOMAINS.SERVICE.isNotNull)

    fun list(
        service: ServiceId,
        environment: EnvironmentId,
        permissions: ResourcePermissions,
    ) = list(
        permissions,
        SERVICE_DOMAINS.SERVICE.eq(service.uuid).and(SERVICE_DOMAINS.ENVIRONMENT.eq(environment.uuid)),
    )

    @Transactional
    fun assign(
        id: DomainId,
        service: ServiceId,
        environment: EnvironmentId,
        permissions: ResourcePermissions,
    ): DomainEntity? {
        val domain = get(id, permissions) ?: return null
        val tenant = domain.tenant.id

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

    @Transactional
    fun delete(
        id: DomainId,
        permissions: ResourcePermissions,
    ): DomainDeleteResult {
        get(id, permissions) ?: return DomainDeleteResult.NotFound

        dsl
            .selectFrom(DOMAINS)
            .where(DOMAINS.ID.eq(id.uuid))
            .forUpdate()
            .fetchOne() ?: return DomainDeleteResult.NotFound

        val domain = get(id, permissions) ?: return DomainDeleteResult.NotFound
        domain.assignment?.let { return DomainDeleteResult.Assigned(it) }

        dsl.deleteFrom(ENTITY_STATUS).where(ENTITY_STATUS.ENTITY.eq(id.uuid)).execute()
        dsl.deleteFrom(ENTITY_HEALTH).where(ENTITY_HEALTH.ENTITY.eq(id.uuid)).execute()

        return if (dsl.deleteFrom(DOMAINS).where(DOMAINS.ID.eq(id.uuid)).execute() == 1) {
            DomainDeleteResult.Deleted
        } else {
            DomainDeleteResult.NotFound
        }
    }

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
        private val ORDER = listOf(DOMAINS.NAME.asc(), DOMAINS.TENANT.asc())

        fun newVerificationToken(): String = RandomSecrets.hexKey(16)
    }
}
