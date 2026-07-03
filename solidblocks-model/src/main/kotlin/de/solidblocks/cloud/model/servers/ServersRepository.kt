package de.solidblocks.cloud.model.servers

import de.solidblocks.cloud.model.BaseRepository
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.ModelConstants.newResourceId
import de.solidblocks.cloud.model.db.tables.references.ENVIRONMENTS
import de.solidblocks.cloud.model.db.tables.references.SERVERS
import de.solidblocks.cloud.model.db.tables.references.SERVER_TYPES
import de.solidblocks.cloud.model.db.tables.references.TENANTS
import de.solidblocks.cloud.model.entities.EnvironmentId
import de.solidblocks.cloud.model.entities.EnvironmentName
import de.solidblocks.cloud.model.entities.EnvironmentResourceId
import de.solidblocks.cloud.model.entities.NamedEntityReference
import de.solidblocks.cloud.model.entities.NamedResourceEntityReference
import de.solidblocks.cloud.model.entities.ServerId
import de.solidblocks.cloud.model.entities.ServerResourceId
import de.solidblocks.cloud.model.entities.ServerTypeId
import de.solidblocks.cloud.model.entities.ServerTypeName
import de.solidblocks.cloud.model.entities.TenantId
import de.solidblocks.cloud.model.entities.TenantName
import de.solidblocks.cloud.model.entities.TenantResourceId
import de.solidblocks.cloud.model.resources.ResourcePermissions
import org.jooq.Condition
import org.jooq.DSLContext
import org.jooq.impl.DSL
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional

/**
 * A server references a [ServerTypeId] and optionally belongs to a tenant and an
 * environment. Lookups apply the standard [ResourcePermissions] conditions: a
 * tenant-scoped permission only sees servers of that tenant, so unscoped servers
 * (tenant is null) are visible to wildcard/admin permissions only.
 */
@Repository
class ServersRepository(
    dsl: DSLContext,
) : BaseRepository<ServerEntity, ServerId>(dsl) {
    @Transactional
    fun create(
        serverType: ServerTypeId,
        name: String,
        tenant: TenantId?,
        environment: EnvironmentId?,
        permissions: ResourcePermissions,
    ): ServerEntity {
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
        .leftJoin(TENANTS)
        .on(SERVERS.TENANT.eq(TENANTS.ID))
        .leftJoin(ENVIRONMENTS)
        .on(SERVERS.ENVIRONMENT.eq(ENVIRONMENTS.ID))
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
            ServerEntity(
                id = ServerId(it.get(SERVERS.ID)!!),
                resourceId = ServerResourceId(it.get(SERVERS.RESOURCE_ID)!!),
                name = it.get(SERVERS.NAME)!!,
                serverType =
                    NamedEntityReference(
                        ServerTypeId(it.get(SERVERS.SERVER_TYPE)!!),
                        ServerTypeName(it.get(SERVER_TYPES.NAME)!!),
                    ),
                tenant =
                    it.get(SERVERS.TENANT)?.let { _ ->
                        NamedResourceEntityReference(
                            TenantId(it.get(TENANTS.ID)!!),
                            TenantResourceId(it.get(TENANTS.RESOURCE_ID)!!),
                            TenantName(it.get(TENANTS.NAME)!!),
                        )
                    },
                environment =
                    it.get(SERVERS.ENVIRONMENT)?.let { _ ->
                        NamedResourceEntityReference(
                            EnvironmentId(it.get(ENVIRONMENTS.ID)!!),
                            EnvironmentResourceId(it.get(ENVIRONMENTS.RESOURCE_ID)!!),
                            EnvironmentName(it.get(ENVIRONMENTS.NAME)!!),
                        )
                    },
                sshPublicKey = it.get(SERVERS.SSH_PUBLIC_KEY),
            )
        }

    override fun get(
        id: ServerId,
        permissions: ResourcePermissions,
    ) = list(permissions, SERVERS.ID.eq(id.uuid)).singleOrNull()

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
    ) = list(permissions, SERVERS.TENANT.eq(tenant.uuid))

    fun list(
        environment: EnvironmentId,
        permissions: ResourcePermissions,
    ) = list(permissions, SERVERS.ENVIRONMENT.eq(environment.uuid))

    @Transactional
    fun updateSshPublicKey(
        id: ServerId,
        sshPublicKey: String,
    ): Boolean =
        dsl
            .update(SERVERS)
            .set(SERVERS.SSH_PUBLIC_KEY, sshPublicKey)
            .set(SERVERS.UPDATED, modelNow())
            .where(SERVERS.ID.eq(id.uuid))
            .execute() == 1
}
