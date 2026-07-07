package de.solidblocks.cloud.backend.server

import de.solidblocks.base.SolidblocksBaseConfiguration
import de.solidblocks.cloud.api.resources.ResourceGroup
import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.backend.jobs.JobManager
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.backend.servertype.ServerTypeService
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelConstants.serverResourceId
import de.solidblocks.cloud.model.ModelConstants.serversResourceId
import de.solidblocks.cloud.model.db.tables.references.SERVERS
import de.solidblocks.cloud.model.entities.ServerId
import de.solidblocks.cloud.model.entities.ServerName
import de.solidblocks.cloud.model.entities.ServerTypeName
import de.solidblocks.cloud.model.entities.TenantId
import de.solidblocks.cloud.model.entities.logText
import de.solidblocks.cloud.model.environments.EnvironmentEntity
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.cloud.model.servers.BaseServerEntity
import de.solidblocks.cloud.model.servers.EnvironmentServerEntity
import de.solidblocks.cloud.model.servers.EnvironmentServersRepository
import de.solidblocks.cloud.model.servers.ServersRepository
import de.solidblocks.cloud.model.servertypes.ServerTypeEntity
import de.solidblocks.core.lookup.SecretLookup
import de.solidblocks.core.secret.SecretService
import de.solidblocks.core.utils.isOpenApiProfile
import de.solidblocks.provider.libvirt.LibvirtVm
import de.solidblocks.ssh.SSHKeyUtils
import de.solidblocks.ssh.toPem
import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.annotation.PostConstruct
import org.springframework.core.env.Environment
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

data class ServerView(
    val server: BaseServerEntity,
    val serverType: ServerTypeEntity,
    val environment: EnvironmentEntity?,
)

@Service
class ServersService(
    private val repository: ServersRepository,
    private val environmentServersRepository: EnvironmentServersRepository,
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
    ): List<ServerView> = repository.listAll(tenant, permissions).map { it.toView(permissions) }

    fun get(
        id: ServerId,
        permissions: ResourcePermissions,
    ): ServerView? = repository.get(id, permissions)?.toView(permissions)

    private fun BaseServerEntity.toView(permissions: ResourcePermissions): ServerView {
        val serverType =
            serverTypeService.get(serverType.id, permissions)
                ?: throw IllegalStateException("server ${id.uuid} references unknown server type")
        val environment =
            (this as? EnvironmentServerEntity)?.let { environmentService.get(it.environment.id, permissions) }
        return ServerView(this, serverType, environment)
    }

    @Transactional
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

        val server = environmentServersRepository.create(resolvedServerType.id, name, environment.id, permissions)
        activityLogService.log(
            server,
            ActivityLogSeverity.info,
            "server '${server.name}' (${server.resourceId.id}) created (${resolvedServerType.name.name})",
        )

        val sshKey = SSHKeyUtils.ED25519.generate().toPem()

        secretService.create(
            SecretType.ServerSshPrivateKey,
            server.id,
            SSHKeyUtils.ED25519.privateKeyToOpenSsh(sshKey.privateKey),
        )
        secretService.create(
            SecretType.ServerSshPublicKey,
            server.id,
            SSHKeyUtils.ED25519.publicKeyToOpenSsh(sshKey.publicKey),
        )

        createJobs(server)

        return ServerView(server, resolvedServerType, environment)
    }

    @PostConstruct
    fun createJobs() {
        if (environment.isOpenApiProfile()) {
            return
        }

        logger.info { "creating tenant jobs" }
        environmentServersRepository.list(adminPermissions()).forEach {
            createJobs(it)
        }
    }

    private fun createJobs(entity: EnvironmentServerEntity) {
        logger.info { "creating jobs for ${entity.logText()}" }
        jobManager.createAndScheduleDiffJob(entity, ServerDiffJob::class.java)
        jobManager.createAndScheduleJob(
            entity,
            ServerHealthCheckJob::class.java,
            baseConfiguration.healthCheckInterval,
        )
    }

    fun createResourceGroup(entity: EnvironmentServerEntity): ResourceGroup {
        val sshPrivateKey = SecretLookup(SecretType.EnvironmentSshPrivateKey, entity.environment.id)
        val sshPublicKey = SecretLookup(SecretType.EnvironmentSshPublicKey, entity.environment.id)

        return ResourceGroup(
            "server-${serverResourceId(entity)}",
            listOf(
                LibvirtVm(
                    serversResourceId(entity),
                    sshPrivateKey,
                    sshPublicKey,
                    cpu = 1,
                    memory = 1,
                    disk = 4,
                    onCreateCallback = {
                        this.updateIpAddresses(entity.id, it.ip, null, adminPermissions())
                    })
            ),
        )
    }

    @Transactional
    fun updateIpAddresses(
        name: ServerName,
        ipAddressV4: String?,
        ipAddressV6: String?,
        permissions: ResourcePermissions,
    ) {
        val server = repository.get(name, permissions)

        if (server == null) {
            logger.warn { "could not update ip address, server $name not found" }
            return
        }

        logger.info { "updating ip address for server $name to ${ipAddressV4}" }
        repository.updateIpAddresses(server.id, ipAddressV4, ipAddressV4, permissions)
    }

    @Transactional
    fun updateIpAddresses(
        id: ServerId,
        ipAddressV4: String?,
        ipAddressV6: String?,
        permissions: ResourcePermissions,
    ) = repository.updateIpAddresses(id, ipAddressV4, ipAddressV6, permissions)


    fun sshPrivateKey(
        id: ServerId,
        permissions: ResourcePermissions,
    ): String? = repository.get(id, permissions)?.let { secretService.get(SecretType.ServerSshPrivateKey, it.id) }

    fun sshPublicKey(
        id: ServerId,
        permissions: ResourcePermissions,
    ): String? = repository.get(id, permissions)?.let { secretService.get(SecretType.ServerSshPublicKey, it.id) }
}
