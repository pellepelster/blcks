package de.solidblocks.cloud.model.servers

import de.solidblocks.cloud.model.BaseRepository
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.ModelConstants.newResourceId
import de.solidblocks.cloud.model.db.tables.references.DEPLOYMENTS
import de.solidblocks.cloud.model.db.tables.references.ENVIRONMENTS
import de.solidblocks.cloud.model.db.tables.references.SERVERS
import de.solidblocks.cloud.model.db.tables.references.SERVER_TYPES
import de.solidblocks.cloud.model.db.tables.references.TENANTS
import de.solidblocks.cloud.model.entities.DeploymentId
import de.solidblocks.cloud.model.entities.DeploymentResourceId
import de.solidblocks.cloud.model.entities.EnvironmentId
import de.solidblocks.cloud.model.entities.EnvironmentName
import de.solidblocks.cloud.model.entities.EnvironmentResourceId
import de.solidblocks.cloud.model.entities.NamedEntityReference
import de.solidblocks.cloud.model.entities.ResourceEntityReference
import de.solidblocks.cloud.model.entities.ServerId
import de.solidblocks.cloud.model.entities.ServerName
import de.solidblocks.cloud.model.entities.ServerResourceId
import de.solidblocks.cloud.model.entities.ServerTypeId
import de.solidblocks.cloud.model.entities.ServerTypeName
import de.solidblocks.cloud.model.entities.TenantId
import de.solidblocks.cloud.model.entities.TenantName
import de.solidblocks.cloud.model.entities.TenantResourceId
import de.solidblocks.cloud.model.environments.EnvironmentEntityReference
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.tenants.TenantEntityReference
import org.jooq.Condition
import org.jooq.DSLContext
import org.jooq.impl.DSL
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional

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
    ): BaseServerEntity {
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
                newResourceId(),
                name,
                serverType.uuid,
                tenant?.uuid,
                environment?.uuid,
                modelNow(),
            ).execute()

        return get(id, permissions)!!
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
        .leftJoin(DEPLOYMENTS)
        .on(SERVERS.DEPLOYMENT.eq(DEPLOYMENTS.ID))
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
                NamedEntityReference(
                    ServerTypeId(it.get(SERVERS.SERVER_TYPE)!!),
                    ServerTypeName(it.get(SERVER_TYPES.NAME)!!),
                )
            val ipAddressV4 = it.get(SERVERS.IP_ADDRESS_V4)
            val ipAddressV6 = it.get(SERVERS.IP_ADDRESS_V6)
            val deployment =
                it.get(DEPLOYMENTS.ID)?.let { deploymentId ->
                    ResourceEntityReference(
                        DeploymentId(deploymentId),
                        DeploymentResourceId(it.get(DEPLOYMENTS.RESOURCE_ID)!!),
                    )
                }
            val tenant =
                it.get(TENANTS.ID)?.let { _ ->
                    TenantEntityReference(
                        TenantId(it.get(TENANTS.ID)!!),
                        TenantResourceId(it.get(TENANTS.RESOURCE_ID)!!),
                        TenantName(it.get(TENANTS.NAME)!!),
                    )
                }

            when {
                it.get(SERVERS.ENVIRONMENT) != null ->
                    EnvironmentServerEntity(
                        id,
                        resourceId,
                        name,
                        serverType,
                        ipAddressV4,
                        ipAddressV6,
                        EnvironmentEntityReference(
                            EnvironmentId(it.get(ENVIRONMENTS.ID)!!),
                            EnvironmentResourceId(it.get(ENVIRONMENTS.RESOURCE_ID)!!),
                            EnvironmentName(it.get(ENVIRONMENTS.NAME)!!),
                            tenant!!,
                        ),
                        deployment,
                    )

                it.get(SERVERS.TENANT) != null ->
                    TenantServerEntity(id, resourceId, name, serverType, ipAddressV4, ipAddressV6, tenant!!)

                else -> ServerEntity(id, resourceId, name, serverType, ipAddressV4, ipAddressV6)
            }
        }

    @Transactional
    fun updateDeployment(
        id: ServerId,
        deployment: DeploymentId?,
        permissions: ResourcePermissions,
    ): BaseServerEntity? {
        get(id, permissions) ?: return null

        dsl
            .update(SERVERS)
            .set(SERVERS.DEPLOYMENT, deployment?.uuid)
            .set(SERVERS.UPDATED, modelNow())
            .where(SERVERS.ID.eq(id.uuid))
            .execute()

        return get(id, permissions)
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

    override fun get(
        id: ServerId,
        permissions: ResourcePermissions,
    ) = list(permissions, SERVERS.ID.eq(id.uuid)).singleOrNull()

    fun get(
        name: ServerName,
        permissions: ResourcePermissions,
    ) = list(permissions, SERVERS.NAME.eq(name.name)).singleOrNull()

    fun get(
        id: ServerResourceId,
        permissions: ResourcePermissions,
    ) = list(permissions, SERVERS.RESOURCE_ID.eq(id.id)).singleOrNull()

    fun list(
        serverType: ServerTypeId,
        permissions: ResourcePermissions,
    ) = list(permissions, SERVERS.SERVER_TYPE.eq(serverType.uuid))

    fun listUnassigned(permissions: ResourcePermissions) =
        list(permissions, SERVERS.TENANT.isNull.and(SERVERS.ENVIRONMENT.isNull))
            .filterIsInstance<ServerEntity>()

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
