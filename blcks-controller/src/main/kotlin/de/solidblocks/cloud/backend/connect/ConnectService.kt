package de.solidblocks.cloud.backend.connect

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.ErrorMessage
import de.solidblocks.base.entities.ConnectDeviceId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.TenantId
import de.solidblocks.cloud.ansible.roles.WireguardPeer
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.backend.server.ServerService
import de.solidblocks.cloud.controller.service.ServiceManagerRegistry
import de.solidblocks.cloud.controller.service.ServiceService
import de.solidblocks.cloud.controller.service.model.ServiceConnectPort
import de.solidblocks.cloud.controller.utils.EntityNotFoundException
import de.solidblocks.cloud.controller.utils.ValidationErrorsException
import de.solidblocks.cloud.controller.utils.throwIfInvalid
import de.solidblocks.cloud.controller.utils.validateEntityName
import de.solidblocks.cloud.model.connect.ConnectDeviceEntity
import de.solidblocks.cloud.model.connect.ConnectDevicesRepository
import de.solidblocks.cloud.model.connect.ConnectNetwork
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.servers.EnvironmentServerEntity
import de.solidblocks.pki.WireguardKeys
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.stereotype.Service

/**
 * Everything a device needs to open a tunnel to one service, and whether it can yet.
 *
 * [ready] is false while the device is not in the peer list the machine is running. The machine is
 * reconciled to include it, which is an ansible run, so the caller asks again rather than waiting
 * on the response.
 */
data class ConnectAccess(
    val device: ConnectDeviceEntity,
    val ready: Boolean,
    val serverName: String,
    val environmentName: String,
    val serviceType: String,
    /** Where the machine's wireguard listens, on the public internet. */
    val endpointHost: String,
    val endpointPort: Int,
    val serverPublicKey: String,
    /** The device's own address inside the tunnel. */
    val clientAddress: String,
    /** The machine's address inside the tunnel; everything is dialed there. */
    val peerAddress: String,
    val ports: List<ServiceConnectPort>,
)

/** One environment a service is deployed in, as something to connect to. */
data class ConnectEnvironment(
    val id: String,
    val name: String,
)

/**
 * What connecting to a service would involve, without doing any of it.
 *
 * A service type that exports no ports has none here, and there is nothing to connect to - which is
 * a thing to say on the page rather than an error.
 */
data class ConnectInfo(
    val serviceName: String,
    val serviceType: String,
    val ports: List<ServiceConnectPort>,
    val environments: List<ConnectEnvironment>,
)

/**
 * Owns the connect devices of a tenant.
 *
 * There is no enrolment step of its own: [connect] enrols a device it has not seen before, and
 * recognises one it has. A separate step would be one more thing to explain and one more thing to
 * forget, and everything it would do happens here anyway.
 */
@Service
class ConnectService(
    private val repository: ConnectDevicesRepository,
    private val serviceService: ServiceService,
    private val deploymentService: DeploymentService,
    private val serverService: ServerService,
    private val serviceManagerRegistry: ServiceManagerRegistry,
    private val activityLogService: ActivityLogService,
) {
    private val logger = KotlinLogging.logger {}

    fun list(
        tenant: TenantId,
        permissions: ResourcePermissions,
    ): List<ConnectDeviceEntity> = repository.list(tenant, permissions)

    /**
     * The devices of [tenant] as the wireguard role takes them, which is what every machine of that
     * tenant is configured with.
     *
     * A peer is named by the device's resource id rather than by its name: the name ends up in a
     * comment in the machine's configuration, and a resource id is stable where a name a person
     * chose is not. The whole list is returned each time - the role writes what it is given, so a
     * device left out here is a device gone from the machine after the next run.
     */
    fun wireguardPeers(
        tenant: TenantId,
        permissions: ResourcePermissions,
    ): List<WireguardPeer> =
        repository.list(tenant, permissions).map {
            WireguardPeer(name = it.resourceId.id, publicKey = it.publicKey, address = it.address)
        }

    fun get(
        id: ConnectDeviceId,
        permissions: ResourcePermissions,
    ): ConnectDeviceEntity? = repository.get(id, permissions)

    /**
     * What a person needs to know before connecting to [service]: which ports it exports and which
     * environments it runs in.
     *
     * Read-only, unlike [connect]. The console shows this, and the console has no device key of its
     * own - asking it to call [connect] would enrol a device that can never open a tunnel.
     */
    fun info(
        service: ServiceId,
        permissions: ResourcePermissions,
    ): ConnectInfo? {
        val resolvedService = serviceService.get(service, permissions) ?: return null
        val manager = serviceManagerRegistry.byType(resolvedService.type) ?: return null

        val ports = manager.connectPorts(resolvedService, serviceService.getConfiguration(service, permissions).orEmpty())

        return ConnectInfo(
            serviceName = resolvedService.name.name,
            serviceType = resolvedService.type,
            ports = ports,
            environments =
                deploymentService.listActive(service, permissions).map {
                    ConnectEnvironment(
                        it.environment.id.uuid
                            .toString(),
                        it.environment.name.name,
                    )
                },
        )
    }

    /**
     * Retires a device. The peer stays on every machine until each is reconciled, so this is
     * "revoked, and gone from the machines within the reconcile window" rather than "gone now".
     */
    fun delete(
        id: ConnectDeviceId,
        permissions: ResourcePermissions,
    ): Boolean {
        val device = repository.get(id, permissions) ?: return false

        // The servers are read before the row goes, so the entry can name them; the peer is on
        // every server of the tenant, not on one, and each drops it at its next reconcile.
        val servers = serverService.list(device.tenant.id, permissions).map { it.server.logText() }

        if (!repository.delete(id, permissions)) return false

        activityLogService.log(
            device,
            ActivityLogSeverity.info,
            if (servers.isEmpty()) {
                "device '${device.name.name}' connection removed"
            } else {
                "device '${device.name.name}' connection removed from ${servers.joinToString()}"
            },
        )
        return true
    }

    /**
     * Access to [service] in one environment for the device holding [publicKey], enrolling it if
     * this tenant has not seen it before.
     *
     * The environment may be left out when the service runs in exactly one, which is the usual
     * case; where it runs in several, naming one is required rather than guessed at.
     */
    fun connect(
        tenant: TenantId,
        service: ServiceId,
        environmentName: String?,
        publicKey: String,
        deviceName: String,
        permissions: ResourcePermissions,
    ): ConnectAccess {
        // The key is what the device says it is; a malformed one would otherwise be found by
        // wg-quick on the machine long after the request that carried it. Reported without the key
        // in it - the caller sent it and can see what it sent.
        if (!WireguardKeys.isValidKey(publicKey)) {
            throw invalid(ErrorCodes.INVALID_VALUE, PUBLIC_KEY_FIELD, "'publicKey' is not a wireguard key")
        }

        // The device names itself, and the name is stored as an entity name - so it is checked
        // here rather than by the repository, where a refusal is a broken invariant.
        validateEntityName(DEVICE_NAME_FIELD, deviceName).throwIfInvalid()

        val resolvedService =
            serviceService.get(service, permissions)
                ?: throw EntityNotFoundException("unknown service '${service.uuid}'")

        // The same answer [info] gives for it: a stored service whose type no manager claims is
        // one nothing here can say anything about.
        val manager =
            serviceManagerRegistry.byType(resolvedService.type)
                ?: throw EntityNotFoundException("service type '${resolvedService.type}' is not known here")

        // Before anything about machines: a type that exports nothing has no tunnel worth opening
        // however well it is deployed, and saying so beats blaming a machine it is never going to
        // have - `pages` serves through the ingress and owns none.
        val ports = manager.connectPorts(resolvedService, serviceService.getConfiguration(service, permissions).orEmpty())
        if (ports.isEmpty()) {
            throw invalid(
                ErrorCodes.CONNECT_NOT_SUPPORTED,
                "",
                "service type '${resolvedService.type}' exports no ports to connect to",
            )
        }

        val deployments = deploymentService.listActive(service, permissions)
        if (deployments.isEmpty()) {
            throw invalid(
                ErrorCodes.NO_ACTIVE_DEPLOYMENT,
                "",
                "${resolvedService.logText()} is not deployed anywhere, so there is nothing to connect to",
            )
        }

        val deployment =
            when {
                environmentName != null ->
                    deployments.firstOrNull { it.environment.name.name == environmentName }
                        ?: throw invalid(
                            ErrorCodes.SERVICE_NOT_IN_ENVIRONMENT,
                            ENVIRONMENT_FIELD,
                            "${resolvedService.logText()} is not deployed in environment '$environmentName', only in " +
                                deployments.joinToString(", ") { "'${it.environment.name.name}'" },
                        )

                deployments.size == 1 -> deployments.single()

                // The environment is optional only while there is one to pick; with several it is
                // a field the request left out rather than a value it got wrong.
                else ->
                    throw invalid(
                        ErrorCodes.REQUIRED,
                        ENVIRONMENT_FIELD,
                        "${resolvedService.logText()} is deployed in more than one environment, name one of " +
                            deployments.joinToString(", ") { "'${it.environment.name.name}'" },
                    )
            }

        // What follows is the rollout on its way up rather than anything the request got wrong, so
        // it reads as "not yet" and the same call succeeds once the machine is there.
        val serverReference =
            deployment.server
                ?: throw invalid(
                    ErrorCodes.CONNECT_NOT_READY,
                    "",
                    "${deployment.logText()} has no machine yet, try again once it is up",
                )

        val view =
            serverService.get(serverReference.id, permissions)
                ?: throw IllegalStateException("${deployment.logText()} references a machine that is not visible")

        val server =
            view.server as? EnvironmentServerEntity
                ?: throw IllegalStateException("${view.server.logText()} is not assigned to an environment")

        val endpointHost =
            server.ipAddressV4
                ?: throw invalid(
                    ErrorCodes.CONNECT_NOT_READY,
                    "",
                    "${server.logText()} has no address yet, try again once it is up",
                )

        val serverPublicKey =
            serverService.wireguardPublicKey(server.id, permissions)
                ?: throw invalid(
                    ErrorCodes.CONNECT_NOT_READY,
                    "",
                    "${server.logText()} has no wireguard key; it was created before connect existed, " +
                        "so it takes a redeployment to get one",
                )

        val known = repository.getByPublicKey(tenant, publicKey, permissions)
        val device = repository.ensure(tenant, deviceName, publicKey, permissions)

        if (known == null) {
            // A device appears without anyone deliberately enrolling it, so the tenant is told.
            activityLogService.log(
                device,
                ActivityLogSeverity.info,
                "device '${device.name.name}' enrolled for connections to ${server.logText()}",
            )
            logger.info { "${device.logText()} enrolled for ${resolvedService.logText()}" }
        }

        repository.touch(device.id)

        val ready = isPeerInstalled(server, device, permissions)
        if (!ready) {
            logger.info { "installing ${device.logText()} on ${server.logText()}" }
            serverService.scheduleApply(server)
        }

        return ConnectAccess(
            device = device,
            ready = ready,
            serverName = server.name.name,
            environmentName = deployment.environment.name.name,
            serviceType = resolvedService.type,
            endpointHost = endpointHost,
            endpointPort = ConnectNetwork.LISTEN_PORT,
            serverPublicKey = serverPublicKey,
            clientAddress = device.address,
            peerAddress = ConnectNetwork.SERVER_ADDRESS,
            ports = ports,
        )
    }

    /**
     * Whether [server] is already running a peer list that holds [device].
     *
     * Compared against when the apply *started*, not when it finished: a device enrolled while a
     * run was already going may not be in what that run applied, and a finish stamp would claim it
     * was. Being wrong in this direction costs one more apply; the other direction would hand out
     * a tunnel that silently does not work.
     */
    private fun isPeerInstalled(
        server: EnvironmentServerEntity,
        device: ConnectDeviceEntity,
        permissions: ResourcePermissions,
    ): Boolean {
        val applied = serverService.wireguardPeersApplied(server.id, permissions) ?: return false
        return !applied.isBefore(device.created)
    }

    /** One unbound or field-bound validation error, which is how [connect] refuses a request. */
    private fun invalid(
        code: ErrorCodes,
        field: String,
        message: String,
    ) = ValidationErrorsException(listOf(ErrorMessage(code, field, message)))

    companion object {
        private const val PUBLIC_KEY_FIELD = "publicKey"
        private const val ENVIRONMENT_FIELD = "environment"
        private const val DEVICE_NAME_FIELD = "deviceName"
    }
}
