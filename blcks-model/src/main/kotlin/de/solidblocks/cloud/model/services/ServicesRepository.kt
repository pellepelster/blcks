package de.solidblocks.cloud.model.services

import de.solidblocks.base.entities.EntityName
import de.solidblocks.base.entities.ResourceGroupId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.ServiceName
import de.solidblocks.base.entities.TenantId
import de.solidblocks.cloud.model.BaseNamedRepository
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.ModelConstants.newResourceId
import de.solidblocks.cloud.model.Page
import de.solidblocks.cloud.model.configuration.VersionedConfigurationsRepository
import de.solidblocks.cloud.model.db.tables.references.DEPLOYMENTS
import de.solidblocks.cloud.model.db.tables.references.ENVIRONMENTS
import de.solidblocks.cloud.model.db.tables.references.RESOURCE_GROUPS
import de.solidblocks.cloud.model.db.tables.references.SERVERS
import de.solidblocks.cloud.model.db.tables.references.SERVICES
import de.solidblocks.cloud.model.db.tables.references.SERVICE_DOMAINS
import de.solidblocks.cloud.model.db.tables.references.SERVICE_ENVIRONMENTS
import de.solidblocks.cloud.model.db.tables.references.SERVICE_ENVIRONMENT_SERVERS
import de.solidblocks.cloud.model.db.tables.references.SERVICE_LINKS
import de.solidblocks.cloud.model.db.tables.references.TENANTS
import de.solidblocks.cloud.model.deployments.DeploymentsRepository
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.status.EntityHealthRepository
import de.solidblocks.cloud.model.status.EntityStatusRepository
import org.jooq.Condition
import org.jooq.DSLContext
import org.jooq.impl.DSL
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional

@Repository
class ServicesRepository(
    dsl: DSLContext,
    val entityHealthRepository: EntityHealthRepository,
    val entityStatusRepository: EntityStatusRepository,
    val configurationRepository: ServiceConfigurationsRepository,
) : BaseNamedRepository<ServiceEntity, ServiceId, ServiceName>(dsl) {
    @Transactional
    fun create(
        resourceGroup: ResourceGroupId,
        name: String,
        type: String,
        permissions: ResourcePermissions,
        configuration: Map<String, Any>? = null,
    ): ServiceEntity {
        EntityName.requireValid(name)

        val id = ServiceId(newId())

        val tenant =
            checkNotNull(
                dsl
                    .select(RESOURCE_GROUPS.TENANT)
                    .from(RESOURCE_GROUPS)
                    .where(RESOURCE_GROUPS.ID.eq(resourceGroup.uuid))
                    .fetchOne(RESOURCE_GROUPS.TENANT),
            ) { "resource group ${resourceGroup.uuid} does not exist" }

        dsl
            .insertInto(SERVICES)
            .columns(
                SERVICES.ID,
                SERVICES.RESOURCE_ID,
                SERVICES.NAME,
                SERVICES.TYPE,
                SERVICES.CREATED,
                SERVICES.RESOURCE_GROUP,
                SERVICES.TENANT,
            ).values(id.uuid, newResourceId(), name, type, modelNow(), resourceGroup.uuid, tenant)
            .execute()

        configurationRepository.write(id, 0, configuration ?: emptyMap())

        return checkNotNull(get(id, permissions)) {
            "created service ${id.uuid} is not visible with the given permissions"
        }
    }

    private fun allocateVersion(id: ServiceId): Int =
        dsl
            .update(SERVICES)
            .set(SERVICES.VERSION, SERVICES.VERSION.plus(1))
            .set(SERVICES.UPDATED, modelNow())
            .where(SERVICES.ID.eq(id.uuid))
            .returning(SERVICES.VERSION)
            .fetchSingle()
            .version!!

    override fun list(
        permissions: ResourcePermissions,
        filter: Condition?,
        limit: Int?,
    ) = list(permissions, filter, limit, showDeleted = false)

    private fun joins() =
        SERVICES
            .leftJoin(RESOURCE_GROUPS)
            .on(SERVICES.RESOURCE_GROUP.eq(RESOURCE_GROUPS.ID))
            .leftJoin(TENANTS)
            .on(SERVICES.TENANT.eq(TENANTS.ID))
            .leftJoin(entityHealthRepository.latestPerEntity(SERVICES.ID))
            .on(DSL.trueCondition())
            .leftJoin(entityStatusRepository.latestPerEntity(SERVICES.ID))
            .on(DSL.trueCondition())

    private fun where(
        permissions: ResourcePermissions,
        filter: Condition?,
        showDeleted: Boolean,
    ) = (if (showDeleted) DSL.noCondition() else SERVICES.DELETED.isNull)
        .and(filter)
        .and(
            createPermissionConditions(
                permissions.permissions,
                tenants = TENANTS,
                resourceGroups = RESOURCE_GROUPS,
            ),
        )

    fun list(
        permissions: ResourcePermissions,
        filter: Condition?,
        limit: Int?,
        showDeleted: Boolean,
    ) = dsl
        .selectFrom(joins())
        .where(where(permissions, filter, showDeleted))
        .orderBy(ORDER)
        .apply { limit?.let { this.limit(it) } }
        .fetch()
        .map {
            it.toServiceEntity(entityHealthRepository, entityStatusRepository)
        }

    fun page(
        permissions: ResourcePermissions,
        filter: Condition?,
        page: Int,
        pageSize: Int,
    ): Page<ServiceEntity> {
        val where = where(permissions, filter, showDeleted = false)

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
                    .map { it.toServiceEntity(entityHealthRepository, entityStatusRepository) }
            },
        )
    }

    override fun get(
        name: ServiceName,
        permissions: ResourcePermissions,
    ) = get(name, permissions, showDeleted = false)

    fun get(
        name: ServiceName,
        permissions: ResourcePermissions,
        showDeleted: Boolean,
    ) = list(permissions, SERVICES.NAME.eq(name.name), null, showDeleted = showDeleted).singleByName(name)

    override fun get(
        id: ServiceId,
        permissions: ResourcePermissions,
    ) = list(permissions, SERVICES.ID.eq(id.uuid)).singleOrNull()

    fun list(
        id: ResourceGroupId,
        permissions: ResourcePermissions,
    ) = list(permissions, SERVICES.RESOURCE_GROUP.eq(id.uuid))

    fun list(
        id: TenantId,
        permissions: ResourcePermissions,
    ) = list(permissions, SERVICES.TENANT.eq(id.uuid))

    fun list(
        id: TenantId,
        type: String,
        permissions: ResourcePermissions,
    ) = list(permissions, SERVICES.TENANT.eq(id.uuid).and(SERVICES.TYPE.eq(type)))

    fun list(
        type: String,
        permissions: ResourcePermissions,
    ) = list(permissions, SERVICES.TYPE.eq(type))

    fun getConfiguration(
        id: ServiceId,
        permissions: ResourcePermissions,
        version: Int? = null,
    ): Map<String, Any>? {
        if (get(id, permissions) == null) {
            return null
        }

        return configurationRepository.read(id, version)
    }

    fun latestConfigurationVersion(id: ServiceId): Int? =
        dsl
            .select(SERVICES.VERSION)
            .from(SERVICES)
            .where(SERVICES.ID.eq(id.uuid))
            .fetchOne()
            ?.value1()

    fun listConfigurationVersions(
        id: ServiceId,
        permissions: ResourcePermissions,
    ): List<VersionedConfigurationsRepository.Version>? {
        get(id, permissions) ?: return null
        return configurationRepository.listVersions(id)
    }

    fun pageConfigurationVersions(
        id: ServiceId,
        permissions: ResourcePermissions,
        page: Int,
        pageSize: Int,
    ): Page<VersionedConfigurationsRepository.Version>? {
        get(id, permissions) ?: return null
        return configurationRepository.pageVersions(id, page, pageSize)
    }

    data class UpdateResult(
        val service: ServiceEntity,
        val configurationVersion: Int?,
    )

    @Transactional
    fun update(
        id: ServiceId,
        configuration: Map<String, Any>?,
        permissions: ResourcePermissions,
    ): UpdateResult? {
        get(id, permissions) ?: return null

        val configurationVersion =
            if (configuration != null) {
                allocateVersion(id).also { configurationRepository.write(id, it, configuration) }
            } else {
                dsl
                    .update(SERVICES)
                    .set(SERVICES.UPDATED, modelNow())
                    .where(SERVICES.ID.eq(id.uuid))
                    .execute()
                null
            }

        return get(id, permissions)?.let { UpdateResult(it, configurationVersion) }
    }

    @Transactional
    fun markDeleted(
        id: ServiceId,
        permissions: ResourcePermissions,
        ignoreLinks: Boolean = false,
    ): ServiceDeleteResult {
        get(id, permissions) ?: return ServiceDeleteResult.NotFound

        dsl
            .selectFrom(SERVICES)
            .where(SERVICES.ID.eq(id.uuid))
            .forUpdate()
            .fetchOne() ?: return ServiceDeleteResult.NotFound

        if (dsl.fetchExists(DEPLOYMENTS, DEPLOYMENTS.SERVICE.eq(id.uuid).and(DeploymentsRepository.DESTROYING))) {
            return ServiceDeleteResult.Undeploying
        }

        if (dsl.fetchExists(DEPLOYMENTS, DEPLOYMENTS.SERVICE.eq(id.uuid).and(DeploymentsRepository.ACTIVE))) {
            return ServiceDeleteResult.Deployed
        }

        if (dsl.fetchExists(
                dsl
                    .selectOne()
                    .from(SERVICE_ENVIRONMENT_SERVERS)
                    .join(SERVICE_ENVIRONMENTS)
                    .on(SERVICE_ENVIRONMENT_SERVERS.SERVICE_ENVIRONMENT.eq(SERVICE_ENVIRONMENTS.ID))
                    .join(SERVERS)
                    .on(SERVICE_ENVIRONMENT_SERVERS.SERVER.eq(SERVERS.ID))
                    .where(
                        SERVICE_ENVIRONMENTS.SERVICE
                            .eq(id.uuid)
                            .and(SERVERS.DELETION_REQUESTED.isNotNull)
                            .and(SERVERS.DELETED.isNull),
                    ),
            )
        ) {
            return ServiceDeleteResult.ServerDeleting
        }

        if (!ignoreLinks && dsl.fetchExists(SERVICE_LINKS, SERVICE_LINKS.TARGET.eq(id.uuid))) {
            return ServiceDeleteResult.Linked
        }

        dsl.deleteFrom(SERVICE_DOMAINS).where(SERVICE_DOMAINS.SERVICE.eq(id.uuid)).execute()

        dsl
            .update(SERVICES)
            .set(SERVICES.DELETED, modelNow())
            .where(SERVICES.ID.eq(id.uuid))
            .execute()

        return ServiceDeleteResult.Deleted
    }

    fun lockCurrent(
        id: ServiceId,
        condition: Condition = DSL.noCondition(),
    ): Boolean =
        dsl
            .select(SERVICES.ID)
            .from(SERVICES)
            .where(
                SERVICES.ID
                    .eq(id.uuid)
                    .and(SERVICES.DELETED.isNull)
                    .and(condition),
            ).forKeyShare()
            .fetchOne() != null

    fun lockCurrent(ids: Collection<ServiceId>): Set<ServiceId> =
        dsl
            .select(SERVICES.ID)
            .from(SERVICES)
            .where(SERVICES.ID.`in`(ids.map { it.uuid }).and(SERVICES.DELETED.isNull))
            .forKeyShare()
            .fetch(SERVICES.ID)
            .filterNotNull()
            .map(::ServiceId)
            .toSet()

    fun deployedEnvironmentNames(id: ServiceId): List<String> =
        dsl
            .selectDistinct(ENVIRONMENTS.NAME)
            .from(DEPLOYMENTS)
            .join(ENVIRONMENTS)
            .on(ENVIRONMENTS.ID.eq(DEPLOYMENTS.ENVIRONMENT))
            .where(DEPLOYMENTS.SERVICE.eq(id.uuid).and(DeploymentsRepository.ACTIVE))
            .orderBy(ENVIRONMENTS.NAME)
            .fetch(ENVIRONMENTS.NAME)
            .filterNotNull()

    fun linkingServiceNames(id: ServiceId): List<String> =
        dsl
            .selectDistinct(SERVICES.NAME)
            .from(SERVICE_LINKS)
            .join(SERVICES)
            .on(SERVICES.ID.eq(SERVICE_LINKS.SERVICE))
            .where(SERVICE_LINKS.TARGET.eq(id.uuid))
            .orderBy(SERVICES.NAME)
            .fetch(SERVICES.NAME)
            .filterNotNull()

    companion object {
        private val ORDER = listOf(SERVICES.NAME.asc(), SERVICES.ID.asc())
    }
}
