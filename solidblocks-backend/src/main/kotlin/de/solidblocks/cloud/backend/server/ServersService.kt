package de.solidblocks.cloud.backend.server

import de.solidblocks.base.SolidblocksBaseConfiguration
import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.backend.jobs.JobManager
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.backend.secret.SecretService
import de.solidblocks.cloud.backend.servertype.ServerTypeService
import de.solidblocks.cloud.backend.utils.isOpenApiProfile
import de.solidblocks.cloud.model.entities.ServerId
import de.solidblocks.cloud.model.entities.ServerTypeName
import de.solidblocks.cloud.model.entities.TenantId
import de.solidblocks.cloud.model.entities.logText
import de.solidblocks.cloud.model.environments.EnvironmentEntity
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.cloud.model.servers.ServerEntity
import de.solidblocks.cloud.model.servers.ServersRepository
import de.solidblocks.cloud.model.servertypes.ServerTypeEntity
import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.annotation.PostConstruct
import org.springframework.core.env.Environment
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

data class ServerView(
    val server: ServerEntity,
    val serverType: ServerTypeEntity,
    val environment: EnvironmentEntity?,
)

@Service
class ServersService(
    private val repository: ServersRepository,
    private val serverTypeService: ServerTypeService,
    private val environmentService: EnvironmentService,
    private val activityLogService: ActivityLogService,
    private val secretService: SecretService,
    private val jobManager: JobManager,
    private val baseConfiguration: SolidblocksBaseConfiguration,
    private val environment: Environment,
) {
    private val logger = KotlinLogging.logger {}

    fun list(
        tenant: TenantId,
        permissions: ResourcePermissions,
    ): List<ServerView> = repository.list(tenant, permissions).map { it.toView(permissions) }

    fun get(
        id: ServerId,
        permissions: ResourcePermissions,
    ): ServerView? = repository.get(id, permissions)?.toView(permissions)

    private fun ServerEntity.toView(permissions: ResourcePermissions): ServerView {
        val serverType =
            serverTypeService.get(serverType.id, permissions)
                ?: throw IllegalStateException("server ${id.uuid} references unknown server type")
        val environment = environment?.let { environmentService.get(it.id, permissions) }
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

        val server = repository.create(resolvedServerType.id, name, tenant, environment.id, permissions)
        activityLogService.log(
            server,
            ActivityLogSeverity.info,
            "server '${server.name}' (${server.resourceId.id}) created (${resolvedServerType.name.name})",
        )
        createJobs(server)

        return ServerView(server, resolvedServerType, environment)
    }

    /** Sets or replaces the server ssh key pair; the private key is stored as a secret. */
    @Transactional
    fun setSshKeyPair(
        id: ServerId,
        sshPrivateKey: String,
        sshPublicKey: String,
        permissions: ResourcePermissions,
    ) {
        val server =
            repository.get(id, permissions)
                ?: throw IllegalArgumentException("server ${id.uuid} not found")

        secretService.rotate(SecretType.ServerSshPrivateKey, server.id, sshPrivateKey)
        repository.updateSshPublicKey(server.id, sshPublicKey)
    }

    fun sshPrivateKey(
        id: ServerId,
        permissions: ResourcePermissions,
    ): String? = repository.get(id, permissions)?.let { secretService.get(SecretType.ServerSshPrivateKey, it.id) }

    @PostConstruct
    fun createJobs() {
        if (environment.isOpenApiProfile()) {
            return
        }

        logger.info { "creating tenant jobs" }
        repository.list(adminPermissions()).forEach {
            createJobs(it)
        }
    }

    private fun createJobs(entity: ServerEntity) {
        logger.info { "creating jobs for ${entity.logText()}" }
        // jobManager.scheduleOneShot(tenant, TenantDiffJob::class.java)
        // jobManager.createAndScheduleDiffJob(tenant, TenantDiffJob::class.java)
        jobManager.createAndScheduleJob(
            entity,
            ServerHealthCheckJob::class.java,
            baseConfiguration.healthCheckInterval,
        )
    }
}
