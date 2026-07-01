package de.solidblocks.cloud.backend.server

import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.backend.servertype.ServerTypeService
import de.solidblocks.cloud.model.entities.ServerId
import de.solidblocks.cloud.model.entities.ServerTypeName
import de.solidblocks.cloud.model.entities.TenantId
import de.solidblocks.cloud.model.environments.EnvironmentEntity
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.servers.ServerEntity
import de.solidblocks.cloud.model.servers.ServersRepository
import de.solidblocks.cloud.model.servertypes.ServerTypeEntity
import org.springframework.stereotype.Service

/**
 * A server instance paired with the [ServerTypeEntity] it was provisioned from and the
 * [EnvironmentEntity] it lives in (when set), so callers get the offering's
 * provider/cpu/memory/disk and its environment without a second lookup.
 */
data class ServerView(
    val server: ServerEntity,
    val serverType: ServerTypeEntity,
    val environment: EnvironmentEntity?,
)

/**
 * Owns the `Server` entity; the only code that talks to [ServersRepository]. A server
 * is provisioned from a server type and lives in a tenant's default environment, so it
 * depends on [ServerTypeService] and [EnvironmentService] rather than their repositories.
 */
@Service
class ServerService(
    private val serversRepository: ServersRepository,
    private val serverTypeService: ServerTypeService,
    private val environmentService: EnvironmentService,
    private val activityLogService: ActivityLogService,
) {
    fun list(
        tenant: TenantId,
        permissions: ResourcePermissions,
    ): List<ServerView> = serversRepository.list(tenant, permissions).map { it.toView(permissions) }

    fun get(
        id: ServerId,
        permissions: ResourcePermissions,
    ): ServerView? = serversRepository.get(id, permissions)?.toView(permissions)

    private fun ServerEntity.toView(permissions: ResourcePermissions): ServerView {
        val serverType =
            serverTypeService.get(serverType, permissions)
                ?: throw IllegalStateException("server ${id.uuid} references unknown server type")
        val environment = environment?.let { environmentService.get(it, permissions) }
        return ServerView(this, serverType, environment)
    }

    fun create(
        tenant: TenantId,
        name: String,
        serverType: String,
        permissions: ResourcePermissions,
    ): ServerView {
        val resolvedServerType =
            serverTypeService.getByName(ServerTypeName(serverType), permissions)
                ?: throw IllegalArgumentException("unknown server type '$serverType'")

        val environment =
            environmentService.getDefault(tenant, permissions)
                ?: throw IllegalStateException("tenant ${tenant.uuid} has no default environment")

        val server = serversRepository.create(resolvedServerType.id, name, tenant, environment.id, permissions)
        activityLogService.log(
            server,
            ActivityLogSeverity.info,
            "server '${server.name}' (${server.resourceId.id}) created (${resolvedServerType.name.name})",
        )
        return ServerView(server, resolvedServerType, environment)
    }
}
