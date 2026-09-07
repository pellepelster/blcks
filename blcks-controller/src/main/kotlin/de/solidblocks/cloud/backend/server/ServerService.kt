package de.solidblocks.cloud.backend.server

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.ErrorMessage
import de.solidblocks.base.RandomSecrets
import de.solidblocks.base.SolidblocksApiAddresses
import de.solidblocks.base.SolidblocksServersConfiguration
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.ServerId
import de.solidblocks.base.entities.ServerName
import de.solidblocks.base.entities.ServerTypeId
import de.solidblocks.base.entities.TenantId
import de.solidblocks.cloud.ansible.roles.CommonRole
import de.solidblocks.cloud.ansible.roles.SbomReportConfig
import de.solidblocks.cloud.ansible.roles.StorageRole
import de.solidblocks.cloud.ansible.roles.WireguardRole
import de.solidblocks.cloud.api.ensureDataVolumeDevice
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.api.resources.BaseInfrastructureResource
import de.solidblocks.cloud.api.resources.ResourceGroup
import de.solidblocks.cloud.backend.connect.ConnectService
import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.backend.health.EntityHealthService
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.backend.servertype.ServerTypeService
import de.solidblocks.cloud.backend.status.EntityStatusService
import de.solidblocks.cloud.controller.jobs.JobManager
import de.solidblocks.cloud.controller.providers.ServerRequest
import de.solidblocks.cloud.controller.providers.ServerResources
import de.solidblocks.cloud.controller.providers.ServerResourcesFactoryRegistry
import de.solidblocks.cloud.controller.utils.ValidationErrorsException
import de.solidblocks.cloud.controller.utils.throwIfInvalid
import de.solidblocks.cloud.controller.utils.validateName
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.ResourceLabels
import de.solidblocks.cloud.model.connect.ConnectNetwork
import de.solidblocks.cloud.model.environments.EnvironmentEntity
import de.solidblocks.cloud.model.log.ActivityLogSeverity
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
     * What the diff and apply jobs last recorded for this server, and whether it answered its last
     * health check.
     *
     * Read here rather than off the entity: those jobs run for a server in an environment and
     * write both against its id (see the note in [EnvironmentServerEntity]), so a server that is
     * not in one has neither and reads as unknown.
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
     * The identity the machine has to answer with, as the openssh public key line. It was minted
     * with the server and installed on the machine's first boot, so a session that is offered
     * anything else is not a session to this machine and is not opened.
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
    // a server's status and health are recorded against its id by the jobs, not held on the
    // entity, so the read model asks for them here - see [ServerView.status]
    private val entityStatusService: EntityStatusService,
    private val entityHealthService: EntityHealthService,
    private val serviceEnvironmentsRepository: ServiceEnvironmentsRepository,
    private val serviceEnvironmentServersRepository: ServiceEnvironmentServersRepository,
    private val secretService: SecretService,
    private val jobManager: JobManager,
    private val serversConfiguration: SolidblocksServersConfiguration,
    // where a machine posts the sbom of what it has installed
    private val apiAddresses: SolidblocksApiAddresses,
    // lazy: the factories report applied addresses back through this service
    @Lazy private val serverResourcesFactoryRegistry: ServerResourcesFactoryRegistry,
    // lazy: connect resolves a machine through this service, and this service builds the
    // wireguard peers out of the devices connect owns
    @Lazy private val connectService: ConnectService,
) {
    private val logger = KotlinLogging.logger {}

    companion object {
        /**
         * The names the two role sets of a machine are told apart by - and with them, the marker
         * scopes they are recorded under. See [AnsibleRoles] for what one shared name costs.
         */
        const val MACHINE_ROLES_SCOPE = "machine"

        const val CONNECT_ROLES_SCOPE = "connect"
    }

    fun list(
        tenant: TenantId,
        permissions: ResourcePermissions,
    ): List<ServerView> = repository.listAll(tenant, permissions).map { it.toView(permissions) }

    fun list(
        environment: EnvironmentId,
        permissions: ResourcePermissions,
    ): List<ServerView> = environmentServersRepository.list(environment, permissions).map { it.toView(permissions) }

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
        val status =
            (this as? EnvironmentServerEntity)?.let { entityStatusService.latest(it)?.status } ?: ServerStatus.unknown
        return ServerView(
            this,
            serverType,
            environment,
            status,
            entityHealthService.latest(id)?.status ?: HealthStatus.unknown,
        )
    }

    /**
     * A server under a name the caller chose, in the tenant's default environment. The name is
     * held to the api's rules here, not in the create below: [createForDeployment] derives its
     * name from three entity names and can legitimately be longer than a typed one may be.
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
     * Creates the machine [service] runs on in [environment] as the slot [role]/[index] of the
     * pair, and places it there.
     *
     * The name is what [ModelConstants.serverName] derives from the pair and the slot, so the name
     * of a machine says which part of the service it is. The resource id is minted up front because
     * the name is built from it; the user never chooses it.
     *
     * The machine, its slot and its wireguard identity are made together, in one transaction: the
     * identity belongs to the slot, so there is no moment where a machine is placed without one.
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

        // Minted with the machine rather than when somebody first connects: a key made on demand
        // would be a key the running configuration does not yet hold.
        //
        // Scoped to the slot, not to this machine and not to the pair. The identity is what a
        // device is told to expect, so a machine that replaces the one in this slot has to answer
        // with the same one or every device that already trusts it stops connecting; and a pair
        // that fills several slots needs an identity per machine, not one they all share. A
        // machine created outside a deployment fills no slot and gets none - nothing connects to
        // it.
        val wireguardKey = WireguardKeys.generate()
        secretService.create(SecretType.ServerWireguardPrivateKey, slot, wireguardKey.privateKey)
        secretService.create(SecretType.ServerWireguardPublicKey, slot, wireguardKey.publicKey)

        return view
    }

    @Transactional
    fun create(
        environment: EnvironmentId,
        name: String,
        serverType: ServerTypeId,
        permissions: ResourcePermissions,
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

        // The machine's own identity, minted here rather than by the machine, so that the first
        // connection to it already knows which key it has to answer with (see
        // [SecretType.ServerSshHostPrivateKey]). It is installed by cloud-init on the first boot.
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
        environmentService.scheduleDiff(resolvedEnvironment)

        // nothing has run against it yet, so it carries neither a status nor a health reading
        return ServerView(server, resolvedServerType, resolvedEnvironment, ServerStatus.unknown, HealthStatus.unknown)
    }

    @PostConstruct
    fun createJobs() =
        jobManager.createJobsForExisting(
            "server",
            { environmentServersRepository.list(adminPermissions()) },
            ::createJobs,
        )

    private fun createJobs(entity: EnvironmentServerEntity) {
        logger.info { "creating jobs for ${entity.logText()}" }

        // Being deleted is what the server does now: reconciling it would build the machine the
        // destroy removes, and a health check would only record that it is going away.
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
    }

    /**
     * Records the tenant's request to destroy the machine, and answers the row as it is now. Null
     * when [permissions] cannot see it. Each refusal of the repository is its own error; asking
     * twice is not one - the request stands, and the reader is told so by the row it gets back.
     *
     * Refused while a service is deployed on the machine: the rollout would go with it, so the
     * deployment is deleted first. Once recorded, the server changes hands - its diff, apply and
     * health check jobs are stopped and [ServerDestroyJob] is scheduled in their place. The stop
     * is best effort; the jobs' own [ServerDiffJob.isRetired] gate is the backstop.
     */
    fun requestDeletion(
        id: ServerId,
        permissions: ResourcePermissions,
    ): BaseServerEntity? {
        val server = repository.get(id, permissions) ?: return null

        when (repository.requestDeletion(id, permissions)) {
            ServerDeletionResult.NotFound -> return null
            ServerDeletionResult.NotActive ->
                refuse(ErrorCodes.REJECTED, "${server.logText()} is already deleted, there is nothing to destroy")
            ServerDeletionResult.HasDeployments ->
                refuse(
                    ErrorCodes.REJECTED,
                    "${server.logText()} still runs a deployed service; delete the deployment before the server",
                )
            ServerDeletionResult.AlreadyRequested -> return server
            ServerDeletionResult.Requested -> {}
        }

        activityLogService.log(server, ActivityLogSeverity.warning, "delete requested for ${server.logText()}")

        // Only an environment server carries jobs; an unassigned or tenant-assigned one has none
        // to hand over, and nothing reconciles it either.
        (repository.get(id, permissions) as? EnvironmentServerEntity)?.let {
            if (!jobManager.stopAndDeleteAllJobsForEntity(it)) {
                logger.warn { "a job of ${it.logText()} outlived the stop, it retires itself on its next run" }
            }
            jobManager.createAndScheduleJob(it, ServerDestroyJob::class.java, serversConfiguration.diffCheckInterval)
        }

        return repository.get(id, permissions)
    }

    /**
     * Records that the destroy went through: called by [ServerDestroyJob] once every resource it
     * could remove is gone. [skipped] names what it could not remove, so the log says what stays
     * behind rather than reporting a clean removal that was not one.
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

    private fun refuse(
        code: ErrorCodes,
        message: String,
    ): Nothing = throw ValidationErrorsException(listOf(ErrorMessage(code, "", message)))

    /**
     * What the machine and everything made beside it is labeled with at the provider.
     *
     * The service comes from the slot the machine fills. A machine that fills none - one a tenant
     * made outside a deployment - carries the labels of its environment alone.
     */
    private fun serverLabels(server: EnvironmentServerEntity) =
        ResourceLabels.service(
            server.environment,
            serviceEnvironmentsRepository.getByServer(server.id, adminPermissions())?.service,
        )

    /**
     * The machine this server is at its provider - the group the server's own diff and apply jobs
     * reconcile. A deployment landing on the server references the machine only through a lookup.
     *
     * The key pair was minted when the server was created: the public half goes to the provider so
     * the machine comes up with it installed, the private half stays a lookup that is resolved by
     * whatever connects later.
     *
     * What the provider is told the machine is called is [ModelConstants.serverResourceName], made
     * of resource ids. The readable name goes with it as a label, not as the name.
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
                    ),
                )

        return ResourceGroup(
            ModelConstants.resourceGroupName(server),
            machine.resources + machineRoles(server, machine) + connectRoles(server, machine),
        )
    }

    /**
     * Where this machine posts the SBOM of what it has installed, and with which secret, or null
     * for a machine that has no api secret yet and therefore has nothing to report with.
     *
     * The same secret the machine reports its ansible events with: it is the one thing the machine
     * is given to say who it is, and the controller resolves the server from it (see
     * `ServerApiTokenAuthenticationFilter`).
     */
    private fun sbomReport(server: EnvironmentServerEntity) =
        apiSecret(server.id, adminPermissions())?.let {
            SbomReportConfig(
                cycloneDxUrl = apiAddresses.cycloneDxReportUrl,
                spdxUrl = apiAddresses.spdxReportUrl,
                apiToken = it,
            )
        }

    /**
     * What every machine has, whatever runs on it: the base packages and the storage roots.
     *
     * These belong to the server rather than to a deployment. A machine's storage is the
     * machine's - the volume is attached to it, not to what it happens to host - and the common
     * role upgrades the machine's packages, which is not work a service rollout should do. A
     * server with no deployment on it yet still needs both.
     *
     * Its own [AnsibleRoles] rather than part of [connectRoles], so it keeps its own marker scope:
     * a device connecting reads these markers and finds them unchanged, instead of re-running an
     * apt upgrade.
     *
     * A deployment applies the storage role again in its own group. That is deliberate - see the
     * note where it does - and safe, because the role never reformats a device and its mount is
     * idempotent.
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
                StorageRole(it.ensureDataVolumeDevice(machine.server)),
            )
        },
    )

    /**
     * The wireguard server a machine runs, so the tenant's connect devices can reach what listens
     * on it. Empty for a machine that fills no slot of a service: it has no wireguard identity,
     * because nothing connects to it.
     *
     * It belongs to the **server's** group rather than to a deployment's, for two reasons. Every
     * machine a service runs on has one, whatever that service is, and this is the one place all
     * of them go through. And the group is its own marker scope, so installing a device applies
     * this role and nothing else
     * - not the database, not the log shipper - which is what keeps a first connection to a few
     * seconds rather than a full reconcile of the machine.
     *
     * The identity it installs is the pair's, not this machine's: see [SecretType.ServerWireguardPrivateKey].
     *
     * Keep this group minimal for that reason: another role added here is another role that runs
     * every time somebody connects.
     */
    private fun connectRoles(
        server: EnvironmentServerEntity,
        machine: ServerResources,
    ): List<AnsibleRoles> {
        // A machine that fills no slot of a service has no wireguard identity, because nothing
        // connects to it - see createForDeployment. Its apply carries no connect roles at all
        // rather than failing over the key it was never given, which would leave the machine
        // without even the base roles the group beside this one installs.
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
     * How to reach [server] over ssh, or null while something is missing: the machine has no
     * address yet, its provider names no login, or no key was ever installed. A server created
     * for a deployment carries its own key pair; older environment-scoped servers only have the
     * environment's - whichever was installed on the machine is the one that opens it. The login
     * is the provider's business: root on hetzner images, debian on the libvirt ones.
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

        // No pinned identity means no session: a machine whose host key is unknown is one nothing
        // here can tell apart from another machine answering on the same address.
        val hostPublicKey = secretService.get(SecretType.ServerSshHostPublicKey, server.id) ?: return null

        return ServerSshAccess(host, user, privateKey, hostPublicKey)
    }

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

    fun sshHostPublicKey(
        id: ServerId,
        permissions: ResourcePermissions,
    ): String? = secret(SecretType.ServerSshHostPublicKey, id, permissions)

    fun apiSecret(
        id: ServerId,
        permissions: ResourcePermissions,
    ): String? = secret(SecretType.ServerApiSecret, id, permissions)

    /**
     * The half of the machine's wireguard identity a device is told to expect. The private half is
     * deliberately not exposed here: only the role that configures the machine reads it, and it
     * does so through a [SecretLookup] the provisioner resolves.
     */
    fun wireguardPublicKey(
        id: ServerId,
        permissions: ResourcePermissions,
    ): String? =
        repository.get(id, permissions)?.let { placementSlot(it.id) }?.let {
            secretService.get(SecretType.ServerWireguardPublicKey, it.id)
        }

    /**
     * The placement slot the machine fills, and so the scope its wireguard identity is kept under.
     * Null for a machine that fills no slot - one an environment owns rather than a deployment -
     * which has no identity.
     */
    private fun placementSlot(server: ServerId): ServiceEnvironmentServerEntity? = serviceEnvironmentServersRepository.getByServer(server)

    /** When this machine last had a connect peer list applied to it, or null if it never has. */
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
     * Reconciles [server] now rather than at the next scheduled diff.
     *
     * Installing a connect device is a change to a role variable, and waiting out the diff interval
     * for it would mean a first connection sits there for minutes with nothing to show for it.
     */
    fun scheduleApply(server: EnvironmentServerEntity) {
        jobManager.scheduleOneShot(server, ServerApplyJob::class.java)
    }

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
