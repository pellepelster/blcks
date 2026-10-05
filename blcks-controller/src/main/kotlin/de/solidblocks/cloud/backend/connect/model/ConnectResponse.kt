package de.solidblocks.cloud.backend.connect.model

import de.solidblocks.cloud.backend.connect.ConnectAccess
import de.solidblocks.cloud.backend.connect.ConnectInfo
import de.solidblocks.cloud.controller.service.model.ServiceConnectPort
import de.solidblocks.cloud.model.connect.ConnectDeviceEntity

data class ConnectRequest(
    val publicKey: String,
    val deviceName: String,
    val environment: String? = null,
)

data class ConnectEndpointResponse(
    val host: String,
    val port: Int,
)

data class ConnectPortResponse(
    val name: String,
    val port: Int,
    val title: String,
    val description: String,
)

data class ConnectResponse(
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

data class ConnectEnvironmentResponse(
    val id: String,
    val name: String,
)

data class ConnectInfoResponse(
    val serviceName: String,
    val serviceType: String,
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
