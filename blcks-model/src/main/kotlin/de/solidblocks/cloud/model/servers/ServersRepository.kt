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
import de.solidblocks.cloud.model.db.tables.references.DEPLOYMENTS
import de.solidblocks.cloud.model.db.tables.references.DEPLOYMENT_INSTANCES
import de.solidblocks.cloud.model.db.tables.references.ENVIRONMENTS
import de.solidblocks.cloud.model.db.tables.references.SERVERS
import de.solidblocks.cloud.model.db.tables.references.SERVER_TYPES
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
 * A server is in exactly one assignment state, mapped from the mutually exclusive
 * tenant/environment columns: unassigned ([ServerEntity]), tenant-assigned
 * ([TenantServerEntity]) or environment-assigned ([EnvironmentServerEntity], the
 * tenant is resolved through the environment). Lookups apply the standard
 * [ResourcePermissions] conditions: a tenant-scoped permission sees the tenant's
 * servers including those of its environments, so unassigned servers are visible
 * to wildcard/admin permissions only.
 *
 * Environment-server specific operations live in [EnvironmentServersRepository],
 * which delegates to this repository.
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
            ).values(
                id.uuid,
                resourceId.id,
                name,
                serverType.uuid,
                tenant?.uuid,
                environment?.uuid,
                modelNow(),
            ).execute()

        return checkNotNull(get(id, permissions)) {
            "created server ${id.uuid} is not visible with the given permissions"
        }
    }

    override fun list(
        permissions: ResourcePermissions,
        filter: Condition?,
        limit: Int?,
    ) = dsl
        .select()
        .from(SERVERS)
        .leftJoin(SERVER_TYPES)
        .on(SERVERS.SERVER_TYPE.eq(SERVER_TYPES.ID))
        .leftJoin(ENVIRONMENTS)
        .on(SERVERS.ENVIRONMENT.eq(ENVIRONMENTS.ID))
        .leftJoin(TENANTS)
        .on(TENANTS.ID.eq(DSL.coalesce(SERVERS.TENANT, ENVIRONMENTS.TENANT)))
        .where(
            DSL
                .noCondition()
                .and(filter)
                .and(
                    createPermissionConditions(
                        permissions.permissions,
                        tenants = TENANTS,
                        environments = ENVIRONMENTS,
                    ),
                ),
        ).orderBy(SERVERS.CREATED.asc())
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

    /**
     * Records that a tenant asked for the machine to be destroyed; the reconcile loop does the rest
     * and sets `deleted` when it is done. Refused while a service is deployed on the machine: the
     * rollout would go with the machine, so the deployment is deleted first.
     *
     * The server row is taken `FOR UPDATE` and held until commit. That is what a deployment landing
     * on this machine waits on: `deployment_instances.server` references it, and the insert holds
     * its target `FOR KEY SHARE`, which only `FOR UPDATE` conflicts with. So no rollout can arrive
     * between the check and the write.
     */
    @Transactional
    fun requestDeletion(
        id: ServerId,
        permissions: ResourcePermissions,
    ): ServerDeletionResult {
        get(id, permissions) ?: return ServerDeletionResult.NotFound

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
     * Records that the destroy went through: the machine is gone and the row is history from here
     * on. Only a server whose deletion was requested and is not yet marked deleted takes it, so a
     * second run of the destroy job after the first went through moves nothing. Returns whether
     * the row was marked.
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

    companion object {
        /** A server that still has its machine: not destroyed. One merely requested is still active. */
        val ACTIVE: Condition = SERVERS.DELETED.isNull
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
     * When this machine last had a connect peer list applied to it, or null if it never has.
     *
     * Deliberately not a field on the entity, for the reason the status is not one either: it is
     * what the apply job wrote about a reconcile, read by the one code path that needs it, rather
     * than something the entity is about.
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
     * Records that the peer list was applied. The apply job states the time its run started, not
     * the time it finished: a device enrolled while a run was already going may not be in what
     * that run applied, and stamping the end would claim it was.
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
    ) = list(permissions, SERVERS.NAME.eq(name.name)).singleByName(name)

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
}
