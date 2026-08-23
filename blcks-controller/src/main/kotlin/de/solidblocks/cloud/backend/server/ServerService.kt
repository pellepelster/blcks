package de.solidblocks.cloud.backend.server

import de.solidblocks.base.RandomSecrets
import de.solidblocks.base.SolidblocksBaseConfiguration
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.ServerId
import de.solidblocks.base.entities.ServerName
import de.solidblocks.base.entities.ServerTypeId
import de.solidblocks.base.entities.TenantId
import de.solidblocks.cloud.api.resources.ResourceGroup
import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.backend.servertype.ServerTypeService
import de.solidblocks.cloud.controller.jobs.JobManager
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.ModelConstants.newResourceId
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
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.core.secret.SecretService
import de.solidblocks.ssh.SSHKeyUtils
import de.solidblocks.ssh.toPem
import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.annotation.PostConstruct
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.security.MessageDigest

data class ServerView(
    val server: BaseServerEntity,
    val serverType: ServerTypeEntity,
    val environment: EnvironmentEntity?,
)

@Service
class ServerService(
    private val repository: ServersRepository,
    private val environmentServersRepository: EnvironmentServersRepository,
    private val serverTypeService: ServerTypeService,
    private val environmentService: EnvironmentService,
    private val activityLogService: ActivityLogService,
    private val secretService: SecretService,
    private val jobManager: JobManager,
    private val baseConfiguration: SolidblocksBaseConfiguration,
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
        serverType: ServerTypeId,
        permissions: ResourcePermissions,
    ): ServerView {
        val environment =
            environmentService.getDefault(tenant, permissions)
                ?: throw IllegalStateException("tenant ${tenant.uuid} has no default environment")

        return create(environment.id, name, serverType, permissions)
    }

    /**
     * Creates the server [service] runs on in [environment], under the name
     * [ModelConstants.serverName] derives for that pair. The resource id is minted up front
     * because the name is built from it; the user never chooses it.
     */
    @Transactional
    fun createForDeployment(
        environment: EnvironmentEntity,
        service: ServiceEntity,
        serverType: ServerTypeId,
        permissions: ResourcePermissions,
    ): ServerView {
        val resourceId = newResourceId()
        return create(
            environment.id,
            ModelConstants.serverName(environment, service, resourceId),
            serverType,
            permissions,
            resourceId,
        )
    }

    @Transactional
    fun create(
        environment: EnvironmentId,
        name: String,
        serverType: ServerTypeId,
        permissions: ResourcePermissions,
        resourceId: String = newResourceId(),
    ): ServerView {
        val resolvedServerType =
            serverTypeService.get(serverType, permissions)
                ?: throw IllegalArgumentException("unknown server type '${serverType.uuid}'")

        val resolvedEnvironment =
            environmentService.get(environment, permissions)
                ?: throw IllegalArgumentException("unknown environment '${environment.uuid}'")

        val server =
            environmentServersRepository.create(
                resolvedServerType.id,
                name,
                resolvedEnvironment.id,
                permissions,
                resourceId,
            )
        activityLogService.log(
            server,
            ActivityLogSeverity.info,
            "${server.logText()} created (${resolvedServerType.logText()})",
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
        secretService.create(SecretType.ServerApiSecret, server.id, RandomSecrets.urlSafeToken())

        createJobs(server)

        return ServerView(server, resolvedServerType, resolvedEnvironment)
    }

    @PostConstruct
    fun createJobs() = jobManager.createJobsForExisting("server", { environmentServersRepository.list(adminPermissions()) }, ::createJobs)

    private fun createJobs(entity: EnvironmentServerEntity) {
        logger.info { "creating jobs for ${entity.logText()}" }
        jobManager.createAndScheduleDiffJob(entity, ServerDiffJob::class.java)
        jobManager.createAndScheduleJob(
            entity,
            ServerHealthCheckJob::class.java,
            baseConfiguration.healthCheckInterval,
        )
    }

    /**
     * A server provisions nothing of its own. What the machine is - its size, its provider, the
     * roles applied to it - belongs to the deployment that runs on it, so its resource group is
     * where all of that lives (see [de.solidblocks.cloud.backend.service.ServiceManager]). This
     * stays as the entity's own group so its diff has something to report, and reports it as up
     * to date.
     */
    fun createResourceGroup(entity: EnvironmentServerEntity) = ResourceGroup(ModelConstants.resourceGroupName(entity))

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

        logger.info { "updating ip address for server $name to $ipAddressV4" }
        repository.updateIpAddresses(server.id, ipAddressV4, ipAddressV6, permissions)
    }

    @Transactional
    fun updateIpAddresses(
        id: ServerId,
        ipAddressV4: String?,
        ipAddressV6: String?,
        permissions: ResourcePermissions,
    ) = repository.updateIpAddresses(id, ipAddressV4, ipAddressV6, permissions)

    /**
     * A secret of the server, or null when [id] is not visible with [permissions] - the
     * visibility check is what the accessors below are for, so none of them may bypass it.
     */
    private fun secret(
        type: SecretType<ServerId>,
        id: ServerId,
        permissions: ResourcePermissions,
    ): String? = repository.get(id, permissions)?.let { secretService.get(type, it.id) }

    fun sshPrivateKey(
        id: ServerId,
        permissions: ResourcePermissions,
    ): String? = secret(SecretType.ServerSshPrivateKey, id, permissions)

    fun sshPublicKey(
        id: ServerId,
        permissions: ResourcePermissions,
    ): String? = secret(SecretType.ServerSshPublicKey, id, permissions)

    fun apiSecret(
        id: ServerId,
        permissions: ResourcePermissions,
    ): String? = secret(SecretType.ServerApiSecret, id, permissions)

    /**
     * Resolves the server owning [candidate] as its api secret, or null if no server matches.
     * Used to authenticate ansible event callbacks, which happens before any tenant context
     * exists - hence the admin-scoped enumeration instead of a permissions parameter.
     *
     * Only environment servers are considered: [create] is the only thing minting a
     * `ServerApiSecret`, and it only ever creates those, so every other server would cost a
     * lookup that cannot match. The remaining scan is still linear in the number of servers
     * and decrypts one secret per candidate - making it a keyed lookup needs a searchable
     * column on the secret, which the encrypted-at-rest storage deliberately does not have.
     */
    fun resolveApiSecret(candidate: String): BaseServerEntity? {
        val expected = candidate.toByteArray()

        return environmentServersRepository.list(adminPermissions()).firstOrNull { server ->
            secretService.get(SecretType.ServerApiSecret, server.id)?.let {
                MessageDigest.isEqual(it.toByteArray(), expected)
            } ?: false
        }
    }
}
