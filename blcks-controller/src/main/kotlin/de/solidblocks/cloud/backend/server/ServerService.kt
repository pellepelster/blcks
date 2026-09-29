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
import de.solidblocks.cloud.controller.jobs.BaseEntityJob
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
    /**
     * What the diff and apply jobs last recorded, and the last health check. Only a server in an
     * environment has jobs, so a server without one reads as unknown - see
     * [EnvironmentServerEntity].
     */
    val status: ServerStatus,
    val health: HealthStatus,
)

/** What opens an ssh session to a server: where it listens, who logs in, and with which key. */
data class ServerSshAccess(
    val host: String,
    val user: String,
    val privateKey: String,
    /**
     * The identity the server has to answer with, as the openssh public key line. A session that
     * is offered anything else is not opened.
     */
    val hostPublicKey: String,
)

@Service
class ServerService(
    private val repository: ServersRepository,
    private val environmentServersRepository: EnvironmentServersRepository,
    private val serverTypeService: ServerTypeService,
    private val environmentService: EnvironmentService,
    private val activityLogService: ActivityLogService,
    // status and health are recorded against the server id by its jobs - see [ServerView.status]
    private val entityStatusService: EntityStatusService,
    private val entityHealthService: EntityHealthService,
    private val serviceEnvironmentsRepository: ServiceEnvironmentsRepository,
    private val serviceEnvironmentServersRepository: ServiceEnvironmentServersRepository,
    private val secretService: SecretService,
    private val jobManager: JobManager,
    // what the maintenance job last found on each server, forgotten when the server is destroyed
    private val maintenanceStateStore: ServerMaintenanceStateStore,
    // whether an environment has a maintenance window, which decides if [ServerMaintenanceJob] runs
    private val maintenanceWindowsRepository: MaintenanceWindowsRepository,
    private val serversConfiguration: SolidblocksServersConfiguration,
    private val limits: SolidblocksLimitsConfiguration,
    // where a server posts the sbom of what it has installed
    private val apiAddresses: SolidblocksApiAddresses,
    // lazy: the factories report applied addresses back through this service
    @Lazy private val serverResourcesFactoryRegistry: ServerResourcesFactoryRegistry,
    // not lazy: a network factory holds nothing that reports back through this service
    private val networkResourcesFactoryRegistry: NetworkResourcesFactoryRegistry,
    // lazy: connect resolves a server through this service, and this service builds the
    // wireguard peers out of the devices connect owns
    @Lazy private val connectService: ConnectService,
) : TenantDeletionStep {
    private val logger = KotlinLogging.logger {}

    companion object {
        /** The request field a server type arrives on, which a refused one is reported against. */
        const val SERVER_TYPE_FIELD = "serverType"

        /**
         * The names the two role sets of a server are told apart by, and the marker scopes they
         * are recorded under. See [AnsibleRoles] for what one shared name costs.
         */
        const val MACHINE_ROLES_SCOPE = "machine"

        const val CONNECT_ROLES_SCOPE = "connect"

        /** Splits the resource id from the secret in an api token. A resource id never holds it. */
        const val API_TOKEN_SEPARATOR = ':'
    }

    /**
     * The machines the tenant has, wherever they are assigned. Destroyed ones are left out: they
     * hold no machine, so they have no status, no health and nothing left to report. One whose
     * delete was only asked for is still there and is listed.
     *
     * The rows of destroyed servers stay, as the history a slot and an activity log point back to.
     */
    fun list(
        tenant: TenantId,
        permissions: ResourcePermissions,
    ): List<ServerView> = repository.listAll(tenant, permissions).filter { it.isActive }.toViews(permissions)

    /**
     * One page of the tenant's machines, oldest first. A destroyed server is left out by the
     * query, so a page holds only rows a reader sees.
     */
    fun page(
        tenant: TenantId,
        permissions: ResourcePermissions,
        page: Int,
        pageSize: Int,
    ): Page<ServerView> = repository.pageAll(tenant, permissions, page, pageSize).mapAll { it.toViews(permissions) }

    /** The machines of the environment; destroyed ones are left out, as in the listing above. */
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

    /**
     * The views of a listing, in order. What a view carries beside the server - its type, its
     * environment, its status and its health - is read once for the whole listing and indexed,
     * so a page costs four reads beside the one that read it, not four per row.
     */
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
        // only a server in an environment has jobs, so only one has a status - see [ServerView.status]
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

    /**
     * A server under a name the caller chose, in the tenant's default environment. The name rules
     * are applied here, not in [create]: a name [createForDeployment] derives may be longer.
     */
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

    /**
     * Creates the server [service] runs on in [environment] as the slot [role]/[index] of the
     * pair, and places it there. The name comes from [ModelConstants.serverName].
     *
     * The server, its slot and its wireguard identity are made in one transaction: the identity
     * belongs to the slot, so a placed server always has one.
     */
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

        // Scoped to the slot: a device is told to expect this identity, so a replacement server
        // in the same slot must answer with it, and each slot of a pair needs its own. A server
        // created outside a deployment fills no slot and gets none.
        //
        // A slot taken over from a machine an undeploy destroyed already has one, and keeps it:
        // minting a second identity would leave every device that trusts the first one behind.
        if (secretService.get(SecretType.ServerWireguardPrivateKey, slot) == null) {
            val wireguardKey = WireguardKeys.generate()
            secretService.create(SecretType.ServerWireguardPrivateKey, slot, wireguardKey.privateKey)
            secretService.create(SecretType.ServerWireguardPublicKey, slot, wireguardKey.publicKey)
        }

        return view
    }

    /**
     * The one wording for a full environment. It names no field: a full environment takes no server
     * whatever type is asked for, so the console renders it as an unbound error above the form.
     */
    private fun limitReached(environment: String) =
        ErrorMessage(
            ErrorCodes.LIMIT_REACHED,
            "",
            "environment '$environment' can have at most ${limits.serversPerEnvironment} servers, " +
                "delete one before you deploy another service into it",
        )

    /**
     * The one place an environment server is made. Both the named create above and
     * [createForDeployment] come through here, so the server limit is held here alone and covers
     * every way a machine is added to an environment.
     *
     * The limit is the decision, not a read a caller could overtake:
     * [EnvironmentServersRepository.lockAndCountActive] holds the environment row until this
     * transaction commits, and the row below is inserted inside it. A deployment that is refused
     * here rolls its whole transaction back, so it leaves no pair, no wireguard identity, no
     * deployment row and no jobs behind; see `DeploymentService.create`.
     */
    @Transactional
    fun create(
        environment: EnvironmentId,
        name: String,
        serverType: ServerTypeId,
        permissions: ResourcePermissions,
    ): ServerView {
        // A server type the caller named and this tenant cannot see: invalid input, reported on the
        // field that carries it, the way `DeploymentService.create` reports the same value.
        val resolvedServerType =
            serverTypeService.get(serverType, permissions)
                ?: refuse(ErrorCodes.INVALID_VALUE, "unknown server type", SERVER_TYPE_FIELD)

        // Not input: every caller resolves the environment before it gets here, so an unknown one
        // is a broken invariant and answers 500 rather than a validation error.
        val resolvedEnvironment =
            environmentService.get(environment, permissions)
                ?: throw IllegalStateException("unknown environment '${environment.uuid}'")

        if (environmentServersRepository.lockAndCountActive(environment) >= limits.serversPerEnvironment) {
            listOf(limitReached(resolvedEnvironment.name.name)).throwIfInvalid()
        }

        // Under the lock the count above took, and in the transaction the insert below is in:
        // two creates into one environment are ordered against each other, thus neither can read
        // one address as free and both then take it.
        //
        // Null for a provider with no network of ours - a libvirt domain has an address on the
        // network of its host and takes none of ours.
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

        // The server's own identity, minted here so the first connection already knows which key
        // to expect (see [SecretType.ServerSshHostPrivateKey]). cloud-init installs it on boot.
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
        // The recurring diff carries a phase of its own, so the first diff of a new server is asked
        // for here rather than waited for; see JobManager.createAndScheduleJob.
        jobManager.scheduleOneShot(server, ServerDiffJob::class.java)
        environmentService.scheduleDiff(resolvedEnvironment)

        // nothing has run against it yet, so it has no status and no health reading
        return ServerView(server, resolvedServerType, resolvedEnvironment, ServerStatus.unknown, HealthStatus.unknown)
    }

    /**
     * Only active servers get their jobs back after a restart. A destroyed one holds no machine,
     * and a destroy job for it would fire once and remove itself. A server with a delete request
     * that did not go through is active and gets the destroy job again; see [createJobs].
     */
    @PostConstruct
    fun createJobs() =
        jobManager.createJobsForExisting(
            "server",
            { environmentServersRepository.listActive(adminPermissions()) },
            ::createJobs,
        )

    private fun createJobs(entity: EnvironmentServerEntity) {
        logger.info { "creating jobs for ${entity.logText()}" }

        // While it is being deleted, a diff would rebuild what the destroy removes.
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
        // Now as well as on the interval: the state is kept in memory only, so a start of the
        // controller would otherwise show no state for up to the whole interval.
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

    /**
     * Schedules [ServerMaintenanceJob] for every active server of [environment] when it has a
     * maintenance window, and deletes it when it has none. Called after the window is set or
     * removed; a server made later gets the job from [createJobs].
     */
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

    /**
     * What the maintenance tab of the server shows: the last check, the next window of its
     * environment, and whether a restart can be asked for by hand. Null when [permissions] cannot
     * see the server.
     */
    fun maintenance(
        id: ServerId,
        permissions: ResourcePermissions,
        now: Instant = Instant.now(),
    ): ServerMaintenanceResponse? {
        get(id, permissions) ?: return null
        val checked = maintenanceStateStore.get(id).toResponse()
        // only a server of an environment has a window, and only such a server is restarted
        val server = environmentServersRepository.get(id, adminPermissions())
        val window = server?.let { maintenanceWindowsRepository.get(it.environment.id, adminPermissions()) }
        val restarting = maintenanceStateStore.isRestarting(id, now)

        return checked.copy(
            nextWindow = window?.occurrenceAfter(now)?.toResponse(),
            restarting = restarting,
            canTrigger = triggerRefusal(server != null, window != null, checked, restarting) == null,
        )
    }

    /**
     * Asks for a restart of the server now, for a server whose environment has no maintenance
     * window. The restart itself is a run of [ServerMaintenanceJob], which checks the server again
     * first. Null when [permissions] cannot see the server.
     */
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

    /** Why a restart cannot be asked for by hand; null when it can. */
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

    /** Checks the server for a pending restart now, e.g. after an apply that upgraded its packages. */
    fun scheduleMaintenanceCheck(server: EnvironmentServerEntity) =
        jobManager.scheduleOneShot(server, ServerMaintenanceCheckJob::class.java)

    /**
     * Records the request to destroy the server and answers the row as it is now. Null when
     * [permissions] cannot see it. Asking twice is not an error; the request stands.
     *
     * Refused while a service is deployed on the server: delete the deployment first. Once
     * recorded, the diff, apply and health check jobs are stopped and [ServerDestroyJob] takes
     * their place. The stop is best effort, with [BaseEntityJob.isDone] as the backstop.
     */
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

    /**
     * Hands the machine from its diff and health check jobs to [ServerDestroyJob], for a server
     * whose delete request is already recorded.
     *
     * The request is written first, and in another transaction, so a failed stop cannot lose it.
     * [requestDeletion] records a tenant's own; the one that closes an undeploy is recorded by
     * [de.solidblocks.cloud.model.deployments.DeploymentsRepository.markDeleted] and brought here
     * by [de.solidblocks.cloud.backend.deployment.DeploymentService].
     *
     * The stop is best effort, with [BaseEntityJob.isDone] as the backstop. Only an environment
     * server carries jobs, so a server in another assignment state is left alone.
     */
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

    /**
     * Asks for the delete of every machine of the tenant that has no request yet, for the tenant
     * delete: the ones assigned to the tenant itself and the ones assigned to its environments.
     *
     * The machines of a deployment are already asked for by the undeploy that closed it, so this
     * finds what no deployment owned. A machine a deployment still runs on is refused and left for
     * the next run of the tenant's destroy job; the deployments go before the servers.
     */
    override fun requestDeletion(tenant: TenantDeletionTarget): Int =
        repository
            .listAll(tenant.id, adminPermissions())
            .filter { it.isActive && it.deletionRequested == null }
            .count { server ->
                runCatching { requestDeletion(server.id, adminPermissions()) != null }
                    .onFailure { logger.info { "no delete requested for ${server.logText()}: ${it.message}" } }
                    .getOrDefault(false)
            }

    /** Done once every machine under the tenant is destroyed, whichever it was assigned to. */
    override fun isDeleted(tenant: TenantDeletionTarget) = repository.listAll(tenant.id, adminPermissions()).none { it.isActive }

    /**
     * Records that the destroy went through. Called by [ServerDestroyJob] when every resource it
     * could remove is gone. [skipped] names what stays behind, so the log does not report a clean
     * removal that was not one.
     */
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

    /**
     * Refuses the call as a validation error. [field] names the request attribute the value came
     * in on, and is empty for a refusal no single field answers for.
     */
    private fun refuse(
        code: ErrorCodes,
        message: String,
        field: String = "",
    ): Nothing = throw ValidationErrorsException(listOf(ErrorMessage(code, field, message)))

    /**
     * What the server and everything made beside it is labeled with at the provider. The service
     * comes from the slot it fills; a server that fills none carries its environment's labels only.
     */
    private fun serverLabels(server: EnvironmentServerEntity) =
        ResourceLabels.service(
            server.environment,
            serviceEnvironmentsRepository.getByServer(server.id, adminPermissions())?.service,
        )

    /**
     * The machine this server is at its provider - the group its diff and apply jobs reconcile.
     *
     * The public half of the key pair goes to the provider so the machine comes up with it
     * installed; the private half stays a lookup. The provider is told
     * [ModelConstants.serverResourceName]; the readable name travels as a label.
     */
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

        // The subnet belongs to the resource group of the environment; this group holds a lookup
        // into it, which resolves by name when the machine is applied. A machine applied before
        // that network exists fails its lookup, and the next reconcile cycle recovers from it -
        // the same window [EnvironmentService.backupBucket] describes for the backup bucket.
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

    /**
     * Where the server posts the SBOM of what it has installed, and with which secret. Null while
     * it has no api secret. The same token it reports ansible events with; the controller
     * resolves the server from it (see [resolveApiToken]).
     */
    private fun sbomReport(server: EnvironmentServerEntity) =
        apiToken(server.id)?.let {
            SbomReportConfig(
                cycloneDxUrl = apiAddresses.cycloneDxReportUrl,
                spdxUrl = apiAddresses.spdxReportUrl,
                apiToken = it,
            )
        }

    /**
     * What every server has, whatever runs on it: the base packages, the tightened ssh daemon and
     * the storage roots. They belong to the server, not to a deployment - the volume is attached to
     * the server, and a package upgrade is not a deployment's work.
     *
     * Its own [AnsibleRoles], so it keeps its own marker scope: a device that connects finds these
     * markers unchanged instead of re-running an apt upgrade. A deployment applies the storage
     * role again in its own group, which is safe because the role is idempotent.
     */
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
                // The controller reaches what runs on the machine through `ssh -L` into its
                // loopback: every deployment health check, and a takeout of a database. Thus
                // local forwarding, which is what those need, and no more - a remote forward
                // would make the machine a way into whatever it can reach.
                SshdRole(tcpForwarding = TcpForwarding.LOCAL),
                StorageRole(it.ensureDataVolumeDevice(machine.server)),
            )
        },
    )

    /**
     * The wireguard server a server runs, so the tenant's connect devices reach what listens on
     * it. Empty for a server that fills no slot, which has no wireguard identity.
     *
     * In the server's group, not a deployment's: every server a service runs on has one. The
     * group is its own marker scope, so installing a device applies this role alone and takes
     * seconds instead of a full reconcile. Keep it minimal for that reason.
     */
    private fun connectRoles(
        server: EnvironmentServerEntity,
        machine: ServerResources,
    ): List<AnsibleRoles> {
        // A server that fills no slot has no wireguard identity - see createForDeployment. It
        // gets no connect roles rather than failing over the key it was never given.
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

    /**
     * How to reach [server] over ssh. Null while it has no address, no login or no key. A server
     * created for a deployment has its own key pair; an older environment-scoped one only has the
     * environment's. The login comes from the provider: root on hetzner, debian on libvirt.
     */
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

        // No pinned host key means no session: the machine cannot be told apart from another one
        // answering on the same address.
        val hostPublicKey = secretService.get(SecretType.ServerSshHostPublicKey, server.id) ?: return null

        return ServerSshAccess(host, user, privateKey, hostPublicKey)
    }

    /**
     * A secret of the server, or null when [id] is not visible with [permissions]. The accessors
     * below exist for this check; none of them may bypass it.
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

    fun sshHostPublicKey(
        id: ServerId,
        permissions: ResourcePermissions,
    ): String? = secret(SecretType.ServerSshHostPublicKey, id, permissions)

    fun apiSecret(
        id: ServerId,
        permissions: ResourcePermissions,
    ): String? = secret(SecretType.ServerApiSecret, id, permissions)

    /**
     * The half of the server's wireguard identity a device is told to expect. The private half is
     * not exposed here; only the role reads it, through a [SecretLookup].
     */
    fun wireguardPublicKey(
        id: ServerId,
        permissions: ResourcePermissions,
    ): String? =
        repository.get(id, permissions)?.let { placementSlot(it.id) }?.let {
            secretService.get(SecretType.ServerWireguardPublicKey, it.id)
        }

    /**
     * The placement slot the server fills, which is the scope its wireguard identity is kept
     * under. Null for a server that fills no slot and has no identity.
     */
    private fun placementSlot(server: ServerId): ServiceEnvironmentServerEntity? = serviceEnvironmentServersRepository.getByServer(server)

    /** When the server last had a connect peer list applied, or null if it never has. */
    fun wireguardPeersApplied(
        id: ServerId,
        permissions: ResourcePermissions,
    ): Instant? = repository.get(id, permissions)?.let { repository.wireguardPeersApplied(it.id) }

    /** Records that the peer list was applied; see [ServersRepository.updateWireguardPeersApplied]. */
    fun updateWireguardPeersApplied(
        id: ServerId,
        applied: Instant,
    ) = repository.updateWireguardPeersApplied(id, applied)

    /**
     * Reconciles [server] now rather than at the next scheduled diff. Installing a connect device
     * changes a role variable, and waiting out the diff interval would delay a first connection
     * by minutes.
     */
    fun scheduleApply(server: EnvironmentServerEntity) {
        jobManager.scheduleOneShot(server, ServerApplyJob::class.java)
    }

    /**
     * The credential a machine authenticates with under the `Server` scheme: `<resourceId>:<secret>`.
     * The resource id lets [resolveApiToken] read one server and decrypt one secret. It is not a
     * secret; the api secret alone is. Null for a server without an api secret.
     */
    fun apiToken(id: ServerId): String? {
        val server = repository.get(id, adminPermissions()) ?: return null
        return apiSecret(server.id, adminPermissions())?.let { "${server.resourceId.id}$API_TOKEN_SEPARATOR$it" }
    }

    /**
     * Resolves the server that owns [token] (see [apiToken]), or null if it matches none. It
     * authenticates machine callbacks, which arrive before a tenant context exists - hence the
     * admin-scoped read.
     *
     * Environment servers only, because [create] mints a `ServerApiSecret` for those alone, and
     * only ones that still have their machine: a destroyed machine sends nothing, and its row
     * keeps the secret it was reached with.
     *
     * Costs one indexed read and at most one decryption, whatever the number of servers. The
     * secret is compared in constant time. An unknown resource id returns before the decryption,
     * which only tells a caller that a resource id exists.
     */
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
