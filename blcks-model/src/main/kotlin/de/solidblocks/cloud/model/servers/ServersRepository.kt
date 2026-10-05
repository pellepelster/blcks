package de.solidblocks.cloud.model.servers

import de.solidblocks.base.entities.EntityName
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.ServerId
import de.solidblocks.base.entities.ServerName
import de.solidblocks.base.entities.ServerResourceId
import de.solidblocks.base.entities.ServerTypeId
import de.solidblocks.base.entities.ServerTypeName
import de.solidblocks.base.entities.TenantId
import de.solidblocks.cloud.model.BaseRepository
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.ModelConstants.newResourceId
import de.solidblocks.cloud.model.Page
import de.solidblocks.cloud.model.db.tables.references.DEPLOYMENTS
import de.solidblocks.cloud.model.db.tables.references.DEPLOYMENT_INSTANCES
import de.solidblocks.cloud.model.db.tables.references.ENVIRONMENTS
import de.solidblocks.cloud.model.db.tables.references.SERVERS
import de.solidblocks.cloud.model.db.tables.references.SERVER_TYPES
import de.solidblocks.cloud.model.db.tables.references.SERVICES
import de.solidblocks.cloud.model.db.tables.references.TENANTS
import de.solidblocks.cloud.model.deployments.DeploymentsRepository
import de.solidblocks.cloud.model.environments.toEnvironmentEntityReference
import de.solidblocks.cloud.model.references.ServerTypeEntityReference
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.tenants.toTenantEntityReference
import org.jooq.Condition
import org.jooq.DSLContext
import org.jooq.impl.DSL
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.time.ZoneOffset

@Repository
class ServersRepository(
    dsl: DSLContext,
) : BaseRepository<BaseServerEntity, ServerId>(dsl) {
    @Transactional
    fun create(
        serverType: ServerTypeId,
        name: String,
        permissions: ResourcePermissions,
    ): ServerEntity = create(serverType, name, tenant = null, environment = null, permissions) as ServerEntity

    @Transactional
    fun create(
        serverType: ServerTypeId,
        name: String,
        tenant: TenantId,
        permissions: ResourcePermissions,
    ): TenantServerEntity = create(serverType, name, tenant = tenant, environment = null, permissions) as TenantServerEntity

    internal fun create(
        serverType: ServerTypeId,
        name: String,
        tenant: TenantId?,
        environment: EnvironmentId?,
        permissions: ResourcePermissions,
        resourceId: ServerResourceId = ServerResourceId(newResourceId()),
        privateIp: String? = null,
    ): BaseServerEntity {
        EntityName.requireValid(name)

        val id = ServerId(newId())

        dsl
            .insertInto(SERVERS)
            .columns(
                SERVERS.ID,
                SERVERS.RESOURCE_ID,
                SERVERS.NAME,
                SERVERS.SERVER_TYPE,
                SERVERS.TENANT,
                SERVERS.ENVIRONMENT,
                SERVERS.CREATED,
                SERVERS.PRIVATE_IP,
            ).values(
                id.uuid,
                resourceId.id,
                name,
                serverType.uuid,
                tenant?.uuid,
                environment?.uuid,
                modelNow(),
                privateIp,
            ).execute()

        return checkNotNull(get(id, permissions)) {
            "created server ${id.uuid} is not visible with the given permissions"
        }
    }

    private fun joins() =
        SERVERS
            .leftJoin(SERVER_TYPES)
            .on(SERVERS.SERVER_TYPE.eq(SERVER_TYPES.ID))
            .leftJoin(ENVIRONMENTS)
            .on(SERVERS.ENVIRONMENT.eq(ENVIRONMENTS.ID))
            .leftJoin(TENANTS)
            .on(TENANTS.ID.eq(DSL.coalesce(SERVERS.TENANT, ENVIRONMENTS.TENANT)))

    private fun where(
        permissions: ResourcePermissions,
        filter: Condition?,
    ) = DSL
        .noCondition()
        .and(filter)
        .and(
            createPermissionConditions(
                permissions.permissions,
                tenants = TENANTS,
                environments = ENVIRONMENTS,
            ),
        )

    override fun list(
        permissions: ResourcePermissions,
        filter: Condition?,
        limit: Int?,
    ) = dsl
        .select()
        .from(joins())
        .where(where(permissions, filter))
        .orderBy(ORDER)
        .apply { limit?.let { this.limit(it) } }
        .fetch()
        .map {
            val id = ServerId(it.get(SERVERS.ID)!!)
            val resourceId = ServerResourceId(it.get(SERVERS.RESOURCE_ID)!!)
            val name = ServerName(it.get(SERVERS.NAME)!!)
            val serverType =
                ServerTypeEntityReference(
                    ServerTypeId(it.get(SERVERS.SERVER_TYPE)!!),
                    ServerTypeName(it.get(SERVER_TYPES.NAME)!!),
                )
            val ipAddressV4 = it.get(SERVERS.IP_ADDRESS_V4)
            val ipAddressV6 = it.get(SERVERS.IP_ADDRESS_V6)
            val tenant = it.get(TENANTS.ID)?.let { _ -> it.toTenantEntityReference() }
            val deletionRequested = it.get(SERVERS.DELETION_REQUESTED)?.toInstant()
            val deleted = it.get(SERVERS.DELETED)?.toInstant()
            val privateIp = it.get(SERVERS.PRIVATE_IP)

            when {
                it.get(SERVERS.ENVIRONMENT) != null ->
                    EnvironmentServerEntity(
                        id,
                        resourceId,
                        name,
                        serverType,
                        ipAddressV4,
                        ipAddressV6,
                        it.toEnvironmentEntityReference(tenant!!),
                        deletionRequested,
                        deleted,
                        privateIp,
                    )

                it.get(SERVERS.TENANT) != null ->
                    TenantServerEntity(
                        id,
                        resourceId,
                        name,
                        serverType,
                        ipAddressV4,
                        ipAddressV6,
                        tenant!!,
                        deletionRequested,
                        deleted,
                    )

                else -> ServerEntity(id, resourceId, name, serverType, ipAddressV4, ipAddressV6, deletionRequested, deleted)
            }
        }

    fun page(
        permissions: ResourcePermissions,
        filter: Condition?,
        page: Int,
        pageSize: Int,
    ): Page<BaseServerEntity> {
        val where = where(permissions, filter)

        return pageOf(
            page,
            pageSize,
            count = { dsl.fetchCount(joins(), where) },
            window = { limit, offset ->
                dsl
                    .select()
                    .from(joins())
                    .where(where)
                    .orderBy(ORDER)
                    .limit(limit)
                    .offset(offset)
                    .fetch()
                    .map {
                        val id = ServerId(it.get(SERVERS.ID)!!)
                        val resourceId = ServerResourceId(it.get(SERVERS.RESOURCE_ID)!!)
                        val name = ServerName(it.get(SERVERS.NAME)!!)
                        val serverType =
                            ServerTypeEntityReference(
                                ServerTypeId(it.get(SERVERS.SERVER_TYPE)!!),
                                ServerTypeName(it.get(SERVER_TYPES.NAME)!!),
                            )
                        val ipAddressV4 = it.get(SERVERS.IP_ADDRESS_V4)
                        val ipAddressV6 = it.get(SERVERS.IP_ADDRESS_V6)
                        val tenant = it.get(TENANTS.ID)?.let { _ -> it.toTenantEntityReference() }
                        val deletionRequested = it.get(SERVERS.DELETION_REQUESTED)?.toInstant()
                        val deleted = it.get(SERVERS.DELETED)?.toInstant()
                        val privateIp = it.get(SERVERS.PRIVATE_IP)

                        when {
                            it.get(SERVERS.ENVIRONMENT) != null ->
                                EnvironmentServerEntity(
                                    id,
                                    resourceId,
                                    name,
                                    serverType,
                                    ipAddressV4,
                                    ipAddressV6,
                                    it.toEnvironmentEntityReference(tenant!!),
                                    deletionRequested,
                                    deleted,
                                    privateIp,
                                )

                            it.get(SERVERS.TENANT) != null ->
                                TenantServerEntity(
                                    id,
                                    resourceId,
                                    name,
                                    serverType,
                                    ipAddressV4,
                                    ipAddressV6,
                                    tenant!!,
                                    deletionRequested,
                                    deleted,
                                )

                            else -> ServerEntity(id, resourceId, name, serverType, ipAddressV4, ipAddressV6, deletionRequested, deleted)
                        }
                    }
            },
        )
    }

    @Transactional
    fun requestDeletion(
        id: ServerId,
        permissions: ResourcePermissions,
    ): ServerDeletionResult {
        get(id, permissions) ?: return ServerDeletionResult.NotFound

        return requestDeletion(id)
    }

    @Transactional
    internal fun requestDeletion(id: ServerId): ServerDeletionResult {
        val row =
            dsl
                .selectFrom(SERVERS)
                .where(SERVERS.ID.eq(id.uuid))
                .forUpdate()
                .fetchOne() ?: return ServerDeletionResult.NotFound

        if (row.deleted != null) return ServerDeletionResult.NotActive
        if (row.deletionRequested != null) return ServerDeletionResult.AlreadyRequested

        if (dsl.fetchExists(
                DSL
                    .select(DEPLOYMENT_INSTANCES.DEPLOYMENT)
                    .from(DEPLOYMENT_INSTANCES)
                    .join(DEPLOYMENTS)
                    .on(DEPLOYMENTS.ID.eq(DEPLOYMENT_INSTANCES.DEPLOYMENT))
                    .where(DEPLOYMENT_INSTANCES.SERVER.eq(id.uuid))
                    .and(DeploymentsRepository.ACTIVE),
            )
        ) {
            return ServerDeletionResult.HasDeployments
        }

        val now = modelNow()
        dsl
            .update(SERVERS)
            .set(SERVERS.DELETION_REQUESTED, now)
            .set(SERVERS.UPDATED, now)
            .where(SERVERS.ID.eq(id.uuid))
            .execute()

        return ServerDeletionResult.Requested
    }

    fun markDeleted(id: ServerId): Boolean {
        val now = modelNow()
        return dsl
            .update(SERVERS)
            .set(SERVERS.DELETED, now)
            .set(SERVERS.UPDATED, now)
            .where(SERVERS.ID.eq(id.uuid))
            .and(SERVERS.DELETION_REQUESTED.isNotNull)
            .and(SERVERS.DELETED.isNull)
            .execute() == 1
    }

    fun deployedServiceNames(id: ServerId): List<String> =
        dsl
            .selectDistinct(SERVICES.NAME)
            .from(DEPLOYMENT_INSTANCES)
            .join(DEPLOYMENTS)
            .on(DEPLOYMENTS.ID.eq(DEPLOYMENT_INSTANCES.DEPLOYMENT))
            .join(SERVICES)
            .on(SERVICES.ID.eq(DEPLOYMENTS.SERVICE))
            .where(DEPLOYMENT_INSTANCES.SERVER.eq(id.uuid))
            .and(DeploymentsRepository.ACTIVE)
            .orderBy(SERVICES.NAME)
            .fetch(SERVICES.NAME)
            .filterNotNull()

    companion object {
        val ACTIVE: Condition = SERVERS.DELETED.isNull

        private val ORDER = listOf(SERVERS.CREATED.asc(), SERVERS.ID.asc())
    }

    @Transactional
    fun updateIpAddresses(
        id: ServerId,
        ipAddressV4: String?,
        ipAddressV6: String?,
        permissions: ResourcePermissions,
    ): BaseServerEntity? {
        get(id, permissions) ?: return null

        dsl
            .update(SERVERS)
            .set(SERVERS.IP_ADDRESS_V4, ipAddressV4)
            .set(SERVERS.IP_ADDRESS_V6, ipAddressV6)
            .set(SERVERS.UPDATED, modelNow())
            .where(SERVERS.ID.eq(id.uuid))
            .execute()

        return get(id, permissions)
    }

    fun wireguardPeersApplied(id: ServerId): Instant? =
        dsl
            .select(SERVERS.WIREGUARD_PEERS_APPLIED)
            .from(SERVERS)
            .where(SERVERS.ID.eq(id.uuid))
            .fetchOne()
            ?.value1()
            ?.toInstant()

    @Transactional
    fun updateWireguardPeersApplied(
        id: ServerId,
        applied: Instant,
    ) {
        dsl
            .update(SERVERS)
            .set(SERVERS.WIREGUARD_PEERS_APPLIED, applied.atOffset(ZoneOffset.UTC))
            .where(SERVERS.ID.eq(id.uuid))
            .execute()
    }

    override fun get(
        id: ServerId,
        permissions: ResourcePermissions,
    ) = list(permissions, SERVERS.ID.eq(id.uuid)).singleOrNull()

    fun get(
        name: ServerName,
        permissions: ResourcePermissions,
    ) = list(permissions, SERVERS.NAME.eq(name.name).and(ACTIVE)).singleByName(name)

    fun get(
        id: ServerResourceId,
        permissions: ResourcePermissions,
    ) = list(permissions, SERVERS.RESOURCE_ID.eq(id.id)).singleOrNull()

    fun list(
        serverType: ServerTypeId,
        permissions: ResourcePermissions,
    ) = list(permissions, SERVERS.SERVER_TYPE.eq(serverType.uuid))

    fun list(
        tenant: TenantId,
        permissions: ResourcePermissions,
    ) = list(permissions, SERVERS.TENANT.eq(tenant.uuid)).filterIsInstance<TenantServerEntity>()

    fun listAll(
        tenant: TenantId,
        permissions: ResourcePermissions,
    ) = list(permissions, SERVERS.TENANT.eq(tenant.uuid).or(ENVIRONMENTS.TENANT.eq(tenant.uuid)))

    fun pageAll(
        tenant: TenantId,
        permissions: ResourcePermissions,
        page: Int,
        pageSize: Int,
    ) = page(
        permissions,
        ACTIVE.and(SERVERS.TENANT.eq(tenant.uuid).or(ENVIRONMENTS.TENANT.eq(tenant.uuid))),
        page,
        pageSize,
    )
}
