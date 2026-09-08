package de.solidblocks.cloud.backend.connect.model

import de.solidblocks.cloud.backend.connect.ConnectAccess
import de.solidblocks.cloud.backend.connect.ConnectInfo
import de.solidblocks.cloud.controller.service.model.ServiceConnectPort
import de.solidblocks.cloud.model.connect.ConnectDeviceEntity

/** What a device sends to reach a service. Only the public half of its key ever leaves the device. */
data class ConnectRequest(
    val publicKey: String,
    val deviceName: String,
    /** Only needed when the service runs in more than one environment. */
    val environment: String? = null,
)

/** Where a machine's wireguard listens, over udp. */
data class ConnectEndpointResponse(
    val host: String,
    val port: Int,
)

/**
 * One port the service exports, as its service manager named it. Advisory: a tunnel reaches the
 * machine, so this says what is worth connecting to rather than what a device is held to.
 */
data class ConnectPortResponse(
    val name: String,
    val port: Int,
    val title: String,
    val description: String,
)

data class ConnectResponse(
    /** `ready` when the tunnel can be opened, `pending` while the device is being installed. */
    val status: String,
    val server: String,
    val environment: String,
    val serviceType: String,
    val endpoint: ConnectEndpointResponse,
    val serverPublicKey: String,
    val clientAddress: String,
    val peerAddress: String,
    val ports: List<ConnectPortResponse>,
    val device: ConnectDeviceResponse,
) {
    companion object {
        const val STATUS_READY = "ready"

        const val STATUS_PENDING = "pending"
    }
}

data class ConnectDeviceResponse(
    val id: String,
    val name: String,
    val address: String,
    val publicKey: String,
    val created: String,
    val lastSeen: String?,
)

/** One environment the service is deployed in, as the connect page offers it. */
data class ConnectEnvironmentResponse(
    val id: String,
    val name: String,
)

/**
 * What the console shows on a service's connect page: the command's ingredients, rather than a
 * tunnel. Nothing here enrols anything.
 */
data class ConnectInfoResponse(
    val serviceName: String,
    val serviceType: String,
    /** False when the service type exports nothing, so there is no tunnel worth opening. */
    val connectable: Boolean,
    val ports: List<ConnectPortResponse>,
    val environments: List<ConnectEnvironmentResponse>,
)

fun ConnectInfo.toResponse() =
    ConnectInfoResponse(
        serviceName = serviceName,
        serviceType = serviceType,
        connectable = ports.isNotEmpty(),
        ports = ports.map { it.toResponse() },
        environments = environments.map { ConnectEnvironmentResponse(it.id, it.name) },
    )

fun ConnectAccess.toResponse() =
    ConnectResponse(
        status = if (ready) ConnectResponse.STATUS_READY else ConnectResponse.STATUS_PENDING,
        server = serverName,
        environment = environmentName,
        serviceType = serviceType,
        endpoint = ConnectEndpointResponse(endpointHost, endpointPort),
        serverPublicKey = serverPublicKey,
        clientAddress = clientAddress,
        peerAddress = peerAddress,
        ports = ports.map { it.toResponse() },
        device = device.toResponse(),
    )

fun ServiceConnectPort.toResponse() = ConnectPortResponse(name, port, title, description)

fun ConnectDeviceEntity.toResponse() =
    ConnectDeviceResponse(
        id = id.uuid.toString(),
        name = name.name,
        address = address,
        publicKey = publicKey,
        created = created.toString(),
        lastSeen = lastSeen?.toString(),
    )
