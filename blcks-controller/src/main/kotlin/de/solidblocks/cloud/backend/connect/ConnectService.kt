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

data class ConnectAccess(
    val device: ConnectDeviceEntity,
    val ready: Boolean,
    val serverName: String,
    val environmentName: String,
    val serviceType: String,
    val endpointHost: String,
    val endpointPort: Int,
    val serverPublicKey: String,
    val clientAddress: String,
    val peerAddress: String,
    val ports: List<ServiceConnectPort>,
)

data class ConnectEnvironment(
    val id: String,
    val name: String,
)

data class ConnectInfo(
    val serviceName: String,
    val serviceType: String,
    val ports: List<ServiceConnectPort>,
    val environments: List<ConnectEnvironment>,
)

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

    fun page(
        tenant: TenantId,
        permissions: ResourcePermissions,
        page: Int,
        pageSize: Int,
    ): Page<ConnectDeviceEntity> = repository.page(tenant, permissions, page, pageSize)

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

    fun delete(
        id: ConnectDeviceId,
        permissions: ResourcePermissions,
    ): Boolean {
        val device = repository.get(id, permissions) ?: return false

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

    fun connect(
        tenant: TenantId,
        service: ServiceId,
        environmentName: String?,
        publicKey: String,
        deviceName: String,
        permissions: ResourcePermissions,
    ): ConnectAccess {
        if (!WireguardKeys.isValidKey(publicKey)) {
            throw invalid(ErrorCodes.INVALID_VALUE, PUBLIC_KEY_FIELD, "'publicKey' is not a wireguard key")
        }

        validateEntityName(DEVICE_NAME_FIELD, deviceName).throwIfInvalid()

        val resolvedService =
            serviceService.get(service, permissions)
                ?: throw EntityNotFoundException("unknown service '${service.uuid}'")

        val manager =
            serviceManagerRegistry.byType(resolvedService.type)
                ?: throw EntityNotFoundException("service type '${resolvedService.type}' is not known here")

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

                else ->
                    throw invalid(
                        ErrorCodes.REQUIRED,
                        ENVIRONMENT_FIELD,
                        "${resolvedService.logText()} is deployed in more than one environment, name one of " +
                            deployments.joinToString(", ") { "'${it.environment.name.name}'" },
                    )
            }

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

    private fun isPeerInstalled(
        server: EnvironmentServerEntity,
        device: ConnectDeviceEntity,
        permissions: ResourcePermissions,
    ): Boolean {
        val applied = serverService.wireguardPeersApplied(server.id, permissions) ?: return false
        return !applied.isBefore(device.created)
    }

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
