package de.solidblocks.cloud.backend.server

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.ErrorMessage
import de.solidblocks.base.RandomSecrets
import de.solidblocks.base.SolidblocksApiAddresses
import de.solidblocks.base.SolidblocksLimitsConfiguration
import de.solidblocks.base.SolidblocksServersConfiguration
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.ServerId
import de.solidblocks.base.entities.ServerName
import de.solidblocks.base.entities.ServerResourceId
import de.solidblocks.base.entities.ServerTypeId
import de.solidblocks.base.entities.TenantId
import de.solidblocks.cloud.ansible.roles.CommonRole
import de.solidblocks.cloud.ansible.roles.SbomReportConfig
import de.solidblocks.cloud.ansible.roles.SshdRole
import de.solidblocks.cloud.ansible.roles.StorageRole
import de.solidblocks.cloud.ansible.roles.TcpForwarding
import de.solidblocks.cloud.ansible.roles.WireguardRole
import de.solidblocks.cloud.api.ensureDataVolumeDevice
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.api.resources.BaseInfrastructureResource
import de.solidblocks.cloud.api.resources.ResourceGroup
import de.solidblocks.cloud.backend.connect.ConnectService
import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.backend.environment.model.toResponse
import de.solidblocks.cloud.backend.health.EntityHealthService
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.backend.server.maintenance.ServerMaintenanceCheckJob
import de.solidblocks.cloud.backend.server.maintenance.ServerMaintenanceJob
import de.solidblocks.cloud.backend.server.maintenance.ServerMaintenanceStateStore
import de.solidblocks.cloud.backend.server.model.ServerMaintenanceResponse
import de.solidblocks.cloud.backend.server.model.ServerMaintenanceStatus
import de.solidblocks.cloud.backend.server.model.toResponse
import de.solidblocks.cloud.backend.servertype.ServerTypeService
import de.solidblocks.cloud.backend.status.EntityStatusService
import de.solidblocks.cloud.controller.jobs.JobManager
import de.solidblocks.cloud.controller.providers.NetworkResourcesFactoryRegistry
import de.solidblocks.cloud.controller.providers.PrivateNetworkPlacement
import de.solidblocks.cloud.controller.providers.ServerRequest
import de.solidblocks.cloud.controller.providers.ServerResources
import de.solidblocks.cloud.controller.providers.ServerResourcesFactoryRegistry
import de.solidblocks.cloud.controller.utils.ValidationErrorsException
import de.solidblocks.cloud.controller.utils.quotedNames
import de.solidblocks.cloud.controller.utils.throwIfInvalid
import de.solidblocks.cloud.controller.utils.validateName
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.Page
import de.solidblocks.cloud.model.ResourceLabels
import de.solidblocks.cloud.model.connect.ConnectNetwork
import de.solidblocks.cloud.model.environments.EnvironmentEntity
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.maintenance.MaintenanceWindowsRepository
import de.solidblocks.cloud.model.network.PrivateNetwork
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.cloud.model.servers.BaseServerEntity
import de.solidblocks.cloud.model.servers.EnvironmentServerEntity
import de.solidblocks.cloud.model.servers.EnvironmentServersRepository
import de.solidblocks.cloud.model.servers.ServerDeletionResult
import de.solidblocks.cloud.model.servers.ServerStatus
import de.solidblocks.cloud.model.servers.ServersRepository
import de.solidblocks.cloud.model.servertypes.ServerTypeEntity
import de.solidblocks.cloud.model.serviceenvironments.ServiceEnvironmentEntity
import de.solidblocks.cloud.model.serviceenvironments.ServiceEnvironmentServerEntity
import de.solidblocks.cloud.model.serviceenvironments.ServiceEnvironmentServersRepository
import de.solidblocks.cloud.model.serviceenvironments.ServiceEnvironmentsRepository
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.core.lookup.SecretLookup
import de.solidblocks.core.secret.SecretService
import de.solidblocks.core.tenant.TenantDeletionStages
import de.solidblocks.core.tenant.TenantDeletionStep
import de.solidblocks.core.tenant.TenantDeletionTarget
import de.solidblocks.pki.WireguardKeys
import de.solidblocks.provisioner.ansible.AnsibleRoles
import de.solidblocks.ssh.SSHKeyUtils
import de.solidblocks.ssh.toPem
import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.annotation.PostConstruct
import org.springframework.context.annotation.Lazy
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.security.MessageDigest
import java.time.Instant

data class ServerView(
    val server: BaseServerEntity,
    val serverType: ServerTypeEntity,
    val environment: EnvironmentEntity?,
    val status: ServerStatus,
    val health: HealthStatus,
)

data class ServerSshAccess(
    val host: String,
    val user: String,
    val privateKey: String,
    val hostPublicKey: String,
)

@Service
class ServerService(
    private val repository: ServersRepository,
    private val environmentServersRepository: EnvironmentServersRepository,
    private val serverTypeService: ServerTypeService,
    private val environmentService: EnvironmentService,
    private val activityLogService: ActivityLogService,
    private val entityStatusService: EntityStatusService,
    private val entityHealthService: EntityHealthService,
    private val serviceEnvironmentsRepository: ServiceEnvironmentsRepository,
    private val serviceEnvironmentServersRepository: ServiceEnvironmentServersRepository,
    private val secretService: SecretService,
    private val jobManager: JobManager,
    private val maintenanceStateStore: ServerMaintenanceStateStore,
    private val maintenanceWindowsRepository: MaintenanceWindowsRepository,
    private val serversConfiguration: SolidblocksServersConfiguration,
    private val limits: SolidblocksLimitsConfiguration,
    private val apiAddresses: SolidblocksApiAddresses,
    @Lazy private val serverResourcesFactoryRegistry: ServerResourcesFactoryRegistry,
    private val networkResourcesFactoryRegistry: NetworkResourcesFactoryRegistry,
    @Lazy private val connectService: ConnectService,
) : TenantDeletionStep {
    private val logger = KotlinLogging.logger {}

    companion object {
        const val SERVER_TYPE_FIELD = "serverType"

        const val MACHINE_ROLES_SCOPE = "machine"

        const val CONNECT_ROLES_SCOPE = "connect"

        const val API_TOKEN_SEPARATOR = ':'
    }

    fun list(
        tenant: TenantId,
        permissions: ResourcePermissions,
    ): List<ServerView> = repository.listAll(tenant, permissions).filter { it.isActive }.toViews(permissions)

    fun page(
        tenant: TenantId,
        permissions: ResourcePermissions,
        page: Int,
        pageSize: Int,
    ): Page<ServerView> = repository.pageAll(tenant, permissions, page, pageSize).mapAll { it.toViews(permissions) }

    fun list(
        environment: EnvironmentId,
        permissions: ResourcePermissions,
    ): List<ServerView> =
        environmentServersRepository
            .list(environment, permissions)
            .filter { it.isActive }
            .toViews(permissions)

    fun get(
        id: ServerId,
        permissions: ResourcePermissions,
    ): ServerView? = repository.get(id, permissions)?.let { listOf(it).toViews(permissions).single() }

    private fun List<BaseServerEntity>.toViews(permissions: ResourcePermissions): List<ServerView> {
        if (isEmpty()) {
            return emptyList()
        }

        val serverTypes = serverTypeService.list(permissions).associateBy { it.id }
        val environmentServers = filterIsInstance<EnvironmentServerEntity>()
        val environments =
            environmentService
                .list(environmentServers.map { it.environment.id }.distinct(), permissions)
                .associateBy { it.id }
        val statuses = entityStatusService.latest(environmentServers)
        val healths = entityHealthService.latest(map { it.id })

        return map { server ->
            ServerView(
                server,
                serverTypes[server.serverType.id]
                    ?: throw IllegalStateException("server ${server.id.uuid} references unknown server type"),
                (server as? EnvironmentServerEntity)?.let { environments[it.environment.id] },
                statuses[server.id.uuid]?.status ?: ServerStatus.unknown,
                healths[server.id.uuid]?.status ?: HealthStatus.unknown,
            )
        }
    }

    @Transactional
    fun create(
        tenant: TenantId,
        name: String,
        serverType: ServerTypeId,
        permissions: ResourcePermissions,
    ): ServerView {
        validateName(name).throwIfInvalid()

        val environment =
            environmentService.getDefault(tenant, permissions)
                ?: throw IllegalStateException("tenant ${tenant.uuid} has no default environment")

        return create(environment.id, name, serverType, permissions)
    }

    @Transactional
    fun createForDeployment(
        environment: EnvironmentEntity,
        service: ServiceEntity,
        serverType: ServerTypeId,
        serviceEnvironment: ServiceEnvironmentEntity,
        permissions: ResourcePermissions,
        role: String = ServiceEnvironmentServersRepository.DEFAULT_ROLE,
        index: Int = 0,
    ): ServerView {
        val view =
            create(
                environment.id,
                ModelConstants.serverName(environment.tenant.name, environment.name, service.name, role, index),
                serverType,
                permissions,
            )

        val slot = serviceEnvironmentsRepository.addServer(serviceEnvironment.id, view.server.id, role, index)

        if (secretService.get(SecretType.ServerWireguardPrivateKey, slot) == null) {
            val wireguardKey = WireguardKeys.generate()
            secretService.create(SecretType.ServerWireguardPrivateKey, slot, wireguardKey.privateKey)
            secretService.create(SecretType.ServerWireguardPublicKey, slot, wireguardKey.publicKey)
        }

        return view
    }

    private fun limitReached(environment: String) =
        ErrorMessage(
            ErrorCodes.LIMIT_REACHED,
            "",
            "environment '$environment' can have at most ${limits.serversPerEnvironment} servers, " +
                "delete one before you deploy another service into it",
        )

    @Transactional
    fun create(
        environment: EnvironmentId,
        name: String,
        serverType: ServerTypeId,
        permissions: ResourcePermissions,
    ): ServerView {
        val resolvedServerType =
            serverTypeService.get(serverType, permissions)
                ?: refuse(ErrorCodes.INVALID_VALUE, "unknown server type", SERVER_TYPE_FIELD)

        val resolvedEnvironment =
            environmentService.get(environment, permissions)
                ?: throw IllegalStateException("unknown environment '${environment.uuid}'")

        if (environmentServersRepository.lockAndCountActive(environment) >= limits.serversPerEnvironment) {
            listOf(limitReached(resolvedEnvironment.name.name)).throwIfInvalid()
        }

        val privateIp =
            networkResourcesFactoryRegistry.forProvider(resolvedServerType.provider)?.let {
                PrivateNetwork.nextFreeAddress(environmentServersRepository.privateIps(environment))
            }

        val server =
            environmentServersRepository.create(
                resolvedServerType.id,
                name,
                resolvedEnvironment.id,
                permissions,
                privateIp,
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

        val sshHostKey = SSHKeyUtils.ED25519.generate().toPem()

        secretService.create(
            SecretType.ServerSshHostPrivateKey,
            server.id,
            SSHKeyUtils.ED25519.privateKeyToOpenSsh(sshHostKey.privateKey),
        )
        secretService.create(
            SecretType.ServerSshHostPublicKey,
            server.id,
            SSHKeyUtils.ED25519.publicKeyToOpenSsh(sshHostKey.publicKey),
        )
        secretService.create(SecretType.ServerApiSecret, server.id, RandomSecrets.urlSafeToken())

        createJobs(server)
        jobManager.scheduleOneShot(server, ServerDiffJob::class.java)
        environmentService.scheduleDiff(resolvedEnvironment)

        return ServerView(server, resolvedServerType, resolvedEnvironment, ServerStatus.unknown, HealthStatus.unknown)
    }

    @PostConstruct
    fun createJobs() =
        jobManager.createJobsForExisting(
            "server",
            { environmentServersRepository.listActive(adminPermissions()) },
            ::createJobs,
        )

    private fun createJobs(entity: EnvironmentServerEntity) {
        logger.info { "creating jobs for ${entity.logText()}" }

        if (entity.deletionRequested != null) {
            jobManager.createAndScheduleJob(entity, ServerDestroyJob::class.java, serversConfiguration.diffCheckInterval)
            return
        }

        jobManager.createAndScheduleJob(entity, ServerDiffJob::class.java, serversConfiguration.diffCheckInterval)
        jobManager.createAndScheduleJob(
            entity,
            ServerHealthCheckJob::class.java,
            serversConfiguration.healthCheckInterval,
        )
        jobManager.createAndScheduleJobNow(
            entity,
            ServerMaintenanceCheckJob::class.java,
            serversConfiguration.maintenanceCheckInterval,
        )
        if (maintenanceWindowsRepository.get(entity.environment.id, adminPermissions()) != null) {
            scheduleMaintenance(entity)
        }
    }

    private fun scheduleMaintenance(server: EnvironmentServerEntity) =
        jobManager.createAndScheduleJob(server, ServerMaintenanceJob::class.java, serversConfiguration.maintenanceInterval)

    fun updateMaintenanceJobs(environment: EnvironmentId) {
        val hasWindow = maintenanceWindowsRepository.get(environment, adminPermissions()) != null
        environmentServersRepository
            .list(environment, adminPermissions())
            .filter { it.isActive && it.deletionRequested == null }
            .forEach { server ->
                if (hasWindow) {
                    scheduleMaintenance(server)
                } else {
                    jobManager.deleteJob(server, ServerMaintenanceJob::class.java)
                }
            }
    }

    fun maintenance(
        id: ServerId,
        permissions: ResourcePermissions,
        now: Instant = Instant.now(),
    ): ServerMaintenanceResponse? {
        get(id, permissions) ?: return null
        val checked = maintenanceStateStore.get(id).toResponse()
        val server = environmentServersRepository.get(id, adminPermissions())
        val window = server?.let { maintenanceWindowsRepository.get(it.environment.id, adminPermissions()) }
        val restarting = maintenanceStateStore.isRestarting(id, now)

        return checked.copy(
            nextWindow = window?.occurrenceAfter(now)?.toResponse(),
            restarting = restarting,
            canTrigger = triggerRefusal(server != null, window != null, checked, restarting) == null,
        )
    }

    fun triggerMaintenance(
        id: ServerId,
        permissions: ResourcePermissions,
    ): ServerMaintenanceResponse? {
        val current = maintenance(id, permissions) ?: return null
        val server = environmentServersRepository.get(id, adminPermissions())
        triggerRefusal(server != null, current.nextWindow != null, current, current.restarting)?.let {
            throw ValidationErrorsException(listOf(ErrorMessage(ErrorCodes.REJECTED, "", it)))
        }

        jobManager.scheduleOneShot(
            server!!,
            ServerMaintenanceJob::class.java,
            mapOf(ServerMaintenanceJob.JOB_DATA_MANUAL to "true"),
        )
        activityLogService.log(server, ActivityLogSeverity.info, "a restart of ${server.logText()} was requested")
        return current
    }

    private fun triggerRefusal(
        inEnvironment: Boolean,
        hasWindow: Boolean,
        checked: ServerMaintenanceResponse,
        restarting: Boolean,
    ): String? =
        when {
            !inEnvironment -> "only a server of an environment is restarted by blcks"
            hasWindow -> "the server is restarted in the maintenance window of its environment"
            !serversConfiguration.maintenanceRebootEnabled -> "restarts are switched off"
            restarting -> "the server is being restarted"
            checked.status != ServerMaintenanceStatus.REBOOT_REQUIRED -> "the server needs no restart"
            else -> null
        }

    fun scheduleMaintenanceCheck(server: EnvironmentServerEntity) =
        jobManager.scheduleOneShot(server, ServerMaintenanceCheckJob::class.java)

    fun requestDeletion(
        id: ServerId,
        permissions: ResourcePermissions,
    ): BaseServerEntity? {
        val server = repository.get(id, permissions) ?: return null

        when (repository.requestDeletion(id, permissions)) {
            ServerDeletionResult.NotFound -> return null
            ServerDeletionResult.NotActive ->
                refuse(ErrorCodes.REJECTED, "${server.logText()} is already deleted, there is nothing to delete")
            ServerDeletionResult.HasDeployments ->
                refuse(
                    ErrorCodes.REJECTED,
                    "${server.logText()} still runs deployed services (${quotedNames(repository.deployedServiceNames(id))}); " +
                        "delete their deployments before the server",
                )
            ServerDeletionResult.AlreadyRequested -> return server
            ServerDeletionResult.Requested -> {}
        }

        activityLogService.log(server, ActivityLogSeverity.warning, "delete requested for ${server.logText()}")

        startDestroy(id)

        return repository.get(id, permissions)
    }

    fun startDestroy(id: ServerId) {
        val server = environmentServersRepository.get(id, adminPermissions()) ?: return

        if (!jobManager.stopAndDeleteAllJobsForEntity(server)) {
            logger.warn { "a job of ${server.logText()} outlived the stop, it removes itself on its next run" }
        }
        maintenanceStateStore.remove(server.id)
        jobManager.createAndScheduleJobNow(server, ServerDestroyJob::class.java, serversConfiguration.diffCheckInterval)
    }

    override val what = "servers"

    override val stage = TenantDeletionStages.SERVERS

    override fun requestDeletion(tenant: TenantDeletionTarget): Int =
        repository
            .listAll(tenant.id, adminPermissions())
            .filter { it.isActive && it.deletionRequested == null }
            .count { server ->
                runCatching { requestDeletion(server.id, adminPermissions()) != null }
                    .onFailure { logger.info { "no delete requested for ${server.logText()}: ${it.message}" } }
                    .getOrDefault(false)
            }

    override fun isDeleted(tenant: TenantDeletionTarget) = repository.listAll(tenant.id, adminPermissions()).none { it.isActive }

    fun markDeleted(
        server: EnvironmentServerEntity,
        skipped: List<BaseInfrastructureResource<*>>,
    ) {
        if (!repository.markDeleted(server.id)) {
            logger.warn { "${server.logText()} was not marked deleted, it is not being deleted or is deleted already" }
            return
        }

        if (skipped.isNotEmpty()) {
            activityLogService.log(
                server,
                ActivityLogSeverity.warning,
                "left behind, no provisioner destroys them: ${skipped.joinToString { it.logText() }}",
            )
        }

        activityLogService.log(server, ActivityLogSeverity.info, "${server.logText()} deleted")
    }

    private fun refuse(
        code: ErrorCodes,
        message: String,
        field: String = "",
    ): Nothing = throw ValidationErrorsException(listOf(ErrorMessage(code, field, message)))

    private fun serverLabels(server: EnvironmentServerEntity) =
        ResourceLabels.service(
            server.environment,
            serviceEnvironmentsRepository.getByServer(server.id, adminPermissions())?.service,
        )

    fun createResourceGroup(server: EnvironmentServerEntity): ResourceGroup {
        val serverType =
            serverTypeService.get(server.serverType.id, adminPermissions())
                ?: throw IllegalStateException("${server.logText()} references unknown server type ${server.serverType.id.uuid}")

        val publicKey =
            secretService.get(SecretType.ServerSshPublicKey, server.id)
                ?: throw IllegalStateException("${server.logText()} has no ssh public key")

        val hostPrivateKey =
            secretService.get(SecretType.ServerSshHostPrivateKey, server.id)
                ?: throw IllegalStateException("${server.logText()} has no ssh host private key")

        val hostPublicKey =
            secretService.get(SecretType.ServerSshHostPublicKey, server.id)
                ?: throw IllegalStateException("${server.logText()} has no ssh host public key")

        val privateNetwork =
            networkResourcesFactoryRegistry.forProvider(serverType.provider)?.let { factory ->
                server.privateIp?.let {
                    PrivateNetworkPlacement(
                        factory.subnetLookup(ModelConstants.environmentResourceName(server.environment)),
                        it,
                    )
                }
            }

        val machine =
            serverResourcesFactoryRegistry
                .forProvider(serverType.provider)
                .create(
                    ServerRequest(
                        ModelConstants.serverResourceName(server),
                        serverLabels(server),
                        server.id,
                        serverType,
                        sshPublicKey = publicKey,
                        sshPublicKeyLookup = SecretLookup(SecretType.ServerSshPublicKey, server.id),
                        sshPrivateKey = SecretLookup(SecretType.ServerSshPrivateKey, server.id),
                        sshHostPrivateKey = hostPrivateKey,
                        sshHostPublicKey = hostPublicKey,
                        sshHostPrivateKeyLookup = SecretLookup(SecretType.ServerSshHostPrivateKey, server.id),
                        sshHostPublicKeyLookup = SecretLookup(SecretType.ServerSshHostPublicKey, server.id),
                        privateNetwork = privateNetwork,
                    ),
                )

        return ResourceGroup(
            ModelConstants.resourceGroupName(server),
            machine.resources + machineRoles(server, machine) + connectRoles(server, machine),
        )
    }

    private fun sbomReport(server: EnvironmentServerEntity) =
        apiToken(server.id)?.let {
            SbomReportConfig(
                cycloneDxUrl = apiAddresses.cycloneDxReportUrl,
                spdxUrl = apiAddresses.spdxReportUrl,
                apiToken = it,
            )
        }

    private fun machineRoles(
        server: EnvironmentServerEntity,
        machine: ServerResources,
    ) = listOf(
        AnsibleRoles(
            machine.server,
            SecretLookup(SecretType.ServerSshPrivateKey, server.id),
            SecretLookup(SecretType.ServerSshHostPublicKey, server.id),
            MACHINE_ROLES_SCOPE,
        ) {
            listOf(
                CommonRole(sbomReport = sbomReport(server)),
                SshdRole(tcpForwarding = TcpForwarding.LOCAL),
                StorageRole(it.ensureDataVolumeDevice(machine.server)),
            )
        },
    )

    private fun connectRoles(
        server: EnvironmentServerEntity,
        machine: ServerResources,
    ): List<AnsibleRoles> {
        placementSlot(server.id) ?: return emptyList()

        return listOf(
            AnsibleRoles(
                machine.server,
                SecretLookup(SecretType.ServerSshPrivateKey, server.id),
                SecretLookup(SecretType.ServerSshHostPublicKey, server.id),
                CONNECT_ROLES_SCOPE,
            ) {
                val privateKey =
                    placementSlot(server.id)?.let { secretService.get(SecretType.ServerWireguardPrivateKey, it.id) }
                        ?: throw IllegalStateException("${server.logText()} has no wireguard key")

                listOf(
                    WireguardRole(
                        privateKey = privateKey,
                        address = ConnectNetwork.SERVER_INTERFACE_ADDRESS,
                        listenPort = ConnectNetwork.LISTEN_PORT,
                        peers = connectService.wireguardPeers(server.environment.tenant.id, adminPermissions()),
                    ),
                )
            },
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

    fun getByName(
        name: ServerName,
        permissions: ResourcePermissions,
    ): BaseServerEntity? = repository.get(name, permissions)

    fun sshAccess(server: BaseServerEntity): ServerSshAccess? {
        val host = server.ipAddressV4 ?: return null
        val user =
            serverTypeService
                .get(server.serverType.id, adminPermissions())
                ?.provider
                ?.let { serverResourcesFactoryRegistry.byType(it.type)?.sshUser }
                ?: return null
        val privateKey =
            secretService.get(SecretType.ServerSshPrivateKey, server.id)
                ?: (server as? EnvironmentServerEntity)?.let { secretService.get(SecretType.EnvironmentSshPrivateKey, it.environment.id) }
                ?: return null

        val hostPublicKey = secretService.get(SecretType.ServerSshHostPublicKey, server.id) ?: return null

        return ServerSshAccess(host, user, privateKey, hostPublicKey)
    }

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

    fun sshHostPublicKey(
        id: ServerId,
        permissions: ResourcePermissions,
    ): String? = secret(SecretType.ServerSshHostPublicKey, id, permissions)

    fun apiSecret(
        id: ServerId,
        permissions: ResourcePermissions,
    ): String? = secret(SecretType.ServerApiSecret, id, permissions)

    fun wireguardPublicKey(
        id: ServerId,
        permissions: ResourcePermissions,
    ): String? =
        repository.get(id, permissions)?.let { placementSlot(it.id) }?.let {
            secretService.get(SecretType.ServerWireguardPublicKey, it.id)
        }

    private fun placementSlot(server: ServerId): ServiceEnvironmentServerEntity? = serviceEnvironmentServersRepository.getByServer(server)

    fun wireguardPeersApplied(
        id: ServerId,
        permissions: ResourcePermissions,
    ): Instant? = repository.get(id, permissions)?.let { repository.wireguardPeersApplied(it.id) }

    fun updateWireguardPeersApplied(
        id: ServerId,
        applied: Instant,
    ) = repository.updateWireguardPeersApplied(id, applied)

    fun scheduleApply(server: EnvironmentServerEntity) {
        jobManager.scheduleOneShot(server, ServerApplyJob::class.java)
    }

    fun apiToken(id: ServerId): String? {
        val server = repository.get(id, adminPermissions()) ?: return null
        return apiSecret(server.id, adminPermissions())?.let { "${server.resourceId.id}$API_TOKEN_SEPARATOR$it" }
    }

    fun resolveApiToken(token: String): BaseServerEntity? {
        val resourceId = token.substringBefore(API_TOKEN_SEPARATOR, "")
        val candidate = token.substringAfter(API_TOKEN_SEPARATOR, "")
        if (resourceId.isEmpty() || candidate.isEmpty()) {
            return null
        }

        val server = environmentServersRepository.getActive(ServerResourceId(resourceId), adminPermissions()) ?: return null
        val expected = secretService.get(SecretType.ServerApiSecret, server.id) ?: return null

        return server.takeIf { MessageDigest.isEqual(expected.toByteArray(), candidate.toByteArray()) }
    }
}
