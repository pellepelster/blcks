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
import de.solidblocks.cloud.model.Page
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
 * [ready] is false while the device is not in the peer list the server runs. Adding it is an
 * ansible run, so the caller asks again rather than wait on the response.
 */
data class ConnectAccess(
    val device: ConnectDeviceEntity,
    val ready: Boolean,
    val serverName: String,
    val environmentName: String,
    val serviceType: String,
    /** Where the server's wireguard listens, on the public internet. */
    val endpointHost: String,
    val endpointPort: Int,
    val serverPublicKey: String,
    /** The device's own address inside the tunnel. */
    val clientAddress: String,
    /** The server's address inside the tunnel; everything is dialed there. */
    val peerAddress: String,
    val ports: List<ServiceConnectPort>,
)

/** One environment a service is deployed in, as something to connect to. */
data class ConnectEnvironment(
    val id: String,
    val name: String,
)

/**
 * What connecting to a service would involve, without doing any of it. A type that exports no
 * ports has none here, which the page says rather than reports as an error.
 */
data class ConnectInfo(
    val serviceName: String,
    val serviceType: String,
    val ports: List<ServiceConnectPort>,
    val environments: List<ConnectEnvironment>,
)

/**
 * Owns the connect devices of a tenant. There is no enrolment step: [connect] enrols a device it
 * has not seen before and recognises one it has.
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

    /** One page of the devices of [tenant], newest enrolment last, as the console's list reads them. */
    fun page(
        tenant: TenantId,
        permissions: ResourcePermissions,
        page: Int,
        pageSize: Int,
    ): Page<ConnectDeviceEntity> = repository.page(tenant, permissions, page, pageSize)

    /**
     * The devices of [tenant] as the wireguard role takes them, which is what every server of the
     * tenant is configured with.
     *
     * A peer is named by the device's resource id, which is stable where a chosen name is not. The
     * whole list is returned each time: the role writes what it is given, so a device left out
     * here is gone from the server after the next run.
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
     * What a person needs to know before connecting to [service]: the ports it exports and the
     * environments it runs in. Read-only, unlike [connect]: the console has no device key, so
     * calling [connect] would enrol a device that can never open a tunnel.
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
     * Retires a device. The peer stays on every server until it is reconciled, so the device is
     * revoked now and gone from the servers within the reconcile window.
     */
    fun delete(
        id: ConnectDeviceId,
        permissions: ResourcePermissions,
    ): Boolean {
        val device = repository.get(id, permissions) ?: return false

        // read before the row goes, so the entry can name them: the peer is on every server of
        // the tenant, and each drops it at its next reconcile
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
     * the tenant has not seen it before. The environment may be left out when the service runs in
     * exactly one; with several it is required.
     */
    fun connect(
        tenant: TenantId,
        service: ServiceId,
        environmentName: String?,
        publicKey: String,
        deviceName: String,
        permissions: ResourcePermissions,
    ): ConnectAccess {
        // a malformed key would otherwise surface in wg-quick on the server, long after the
        // request that carried it. The error does not repeat the key back.
        if (!WireguardKeys.isValidKey(publicKey)) {
            throw invalid(ErrorCodes.INVALID_VALUE, PUBLIC_KEY_FIELD, "'publicKey' is not a wireguard key")
        }

        // the device names itself, so the name is checked here rather than by the repository
        validateEntityName(DEVICE_NAME_FIELD, deviceName).throwIfInvalid()

        val resolvedService =
            serviceService.get(service, permissions)
                ?: throw EntityNotFoundException("unknown service '${service.uuid}'")

        // the same answer [info] gives: no manager claims the type, so nothing can be said
        val manager =
            serviceManagerRegistry.byType(resolvedService.type)
                ?: throw EntityNotFoundException("service type '${resolvedService.type}' is not known here")

        // Before anything about servers: a type that exports nothing has no tunnel worth opening,
        // and `pages` never owns a server to blame.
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

                // optional only while there is one to pick; with several it is a missing field
                else ->
                    throw invalid(
                        ErrorCodes.REQUIRED,
                        ENVIRONMENT_FIELD,
                        "${resolvedService.logText()} is deployed in more than one environment, name one of " +
                            deployments.joinToString(", ") { "'${it.environment.name.name}'" },
                    )
            }

        // what follows is the deployment on its way up, not a bad request, so it reads as
        // "not yet" and the same call succeeds once the server is there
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
     * Whether [server] already runs a peer list that holds [device].
     *
     * Compared against when the apply started, not when it finished: a device enrolled during a
     * run may not be in what that run applied. Being wrong this way costs one more apply; the
     * other way hands out a tunnel that does not work.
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
