package de.solidblocks.cloud.model.servers

import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.ServerId
import de.solidblocks.base.entities.ServerResourceId
import de.solidblocks.base.entities.ServerTypeId
import de.solidblocks.base.entities.TenantId
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.Repository
import de.solidblocks.cloud.model.db.tables.references.ENVIRONMENTS
import de.solidblocks.cloud.model.db.tables.references.SERVERS
import de.solidblocks.cloud.model.resources.ResourcePermissions
import org.jooq.Condition
import org.jooq.impl.DSL
import org.springframework.transaction.annotation.Transactional

/**
 * Typed view on the servers table for [EnvironmentServerEntity] only. Delegates all
 * querying to [ServersRepository] (shared joins, mapping and permission scoping) and
 * pins the assignment state in SQL, so lookups of servers in another state return
 * null/empty instead of a differently-typed entity.
 */
@org.springframework.stereotype.Repository
class EnvironmentServersRepository(
    private val servers: ServersRepository,
) : Repository<EnvironmentServerEntity, ServerId> {
    @Transactional
    fun create(
        serverType: ServerTypeId,
        name: String,
        environment: EnvironmentId,
        permissions: ResourcePermissions,
        resourceId: String = ModelConstants.newResourceId(),
    ): EnvironmentServerEntity =
        servers.create(
            serverType,
            name,
            tenant = null,
            environment = environment,
            permissions,
            resourceId,
        ) as EnvironmentServerEntity

    override fun list(
        permissions: ResourcePermissions,
        filter: Condition?,
        limit: Int?,
    ): List<EnvironmentServerEntity> =
        servers
            .list(permissions, SERVERS.ENVIRONMENT.isNotNull.and(filter ?: DSL.noCondition()), limit)
            .filterIsInstance<EnvironmentServerEntity>()

    override fun get(
        id: ServerId,
        permissions: ResourcePermissions,
    ) = servers.get(id, permissions) as? EnvironmentServerEntity

    fun get(
        id: ServerResourceId,
        permissions: ResourcePermissions,
    ) = servers.get(id, permissions) as? EnvironmentServerEntity

    fun list(
        environment: EnvironmentId,
        permissions: ResourcePermissions,
    ) = list(permissions, SERVERS.ENVIRONMENT.eq(environment.uuid))

    /** All environment servers under a tenant, resolved via the environments of that tenant. */
    fun list(
        tenant: TenantId,
        permissions: ResourcePermissions,
    ) = list(permissions, ENVIRONMENTS.TENANT.eq(tenant.uuid))
}
