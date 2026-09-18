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

/**
 * A server is in one assignment state, from the mutually exclusive tenant and environment columns:
 * unassigned ([ServerEntity]), tenant-assigned ([TenantServerEntity]) or environment-assigned
 * ([EnvironmentServerEntity], whose tenant comes through the environment).
 *
 * Lookups apply the usual [ResourcePermissions] conditions: a tenant-scoped permission sees the
 * tenant's servers and those of its environments, so an unassigned server needs admin permissions.
 * Environment-server operations live in [EnvironmentServersRepository], which delegates here.
 */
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

    /** One page of the servers [filter] matches, oldest first, in the order [ORDER] fixes. */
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

    /**
     * Records that a tenant asked for the server to be destroyed; the reconcile loop sets `deleted`
     * when it is done. Refused while a service is deployed on it, so the deployment goes first.
     *
     * The server row is taken `FOR UPDATE` until commit. A deployment landing on this server waits
     * on that: `deployment_instances.server` references it, and the insert holds its target `FOR
     * KEY SHARE`, which only `FOR UPDATE` conflicts with.
     */
    @Transactional
    fun requestDeletion(
        id: ServerId,
        permissions: ResourcePermissions,
    ): ServerDeletionResult {
        get(id, permissions) ?: return ServerDeletionResult.NotFound

        return requestDeletion(id)
    }

    /**
     * [requestDeletion] without a visibility check, for a caller inside the model that reached the
     * machine through a row it had already checked.
     *
     * [de.solidblocks.cloud.model.deployments.DeploymentsRepository.markDeleted] asks for the
     * machines of a deployment whose undeploy is complete, and it reaches them through that
     * deployment's own instances.
     */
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

    /**
     * Records that the destroy went through and the row is history. Only a server with a deletion
     * request that is not yet deleted takes it, so a second destroy run moves nothing. Returns
     * whether the row was marked.
     */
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

    /**
     * The names of the services with an active deployment on the server [id], which keep it from
     * being deleted ([requestDeletion]). For the refusal to name what has to go first.
     */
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
        /** A server that still has its machine: not destroyed. One merely requested is still active. */
        val ACTIVE: Condition = SERVERS.DELETED.isNull

        /**
         * A total order over the servers, oldest first. `created` alone can tie at microsecond
         * precision, so the id settles it; without a total order two reads of one page can answer
         * different rows.
         */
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

    /**
     * When the server last had a connect peer list applied, or null if it never has. Not a field on
     * the entity, like the status: it is what the apply job wrote about a reconcile.
     */
    fun wireguardPeersApplied(id: ServerId): Instant? =
        dsl
            .select(SERVERS.WIREGUARD_PEERS_APPLIED)
            .from(SERVERS)
            .where(SERVERS.ID.eq(id.uuid))
            .fetchOne()
            ?.value1()
            ?.toInstant()

    /**
     * Records that the peer list was applied. The apply job states when its run started, not when
     * it finished: a device enrolled during a run may not be in what that run applied.
     */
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
        // A name is unique within its environment or tenant (idx_servers_environment_name,
        // idx_servers_tenant_name), not across them, and an unassigned server's not at all - so
        // a name-only lookup can match several, and that surfaces as an error rather than
        // singleOrNull's silent null.
        //
        // Destroyed servers are left out, the way the indexes do: a name a destroyed server gave
        // up is made again by the next server in its place, and the caller means that one.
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

    /** All servers under a tenant, assigned directly or via one of its environments. */
    fun listAll(
        tenant: TenantId,
        permissions: ResourcePermissions,
    ) = list(permissions, SERVERS.TENANT.eq(tenant.uuid).or(ENVIRONMENTS.TENANT.eq(tenant.uuid)))

    /**
     * One page of the servers a tenant still has a machine for, assigned directly or via one of
     * its environments. Destroyed ones are left out here rather than by the reader, so a page is
     * full whenever there is more to show.
     */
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
