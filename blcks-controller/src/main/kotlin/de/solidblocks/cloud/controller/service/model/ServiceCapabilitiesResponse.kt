package de.solidblocks.cloud.controller.service.model

import de.solidblocks.cloud.controller.service.ServiceCapabilities

data class ServiceCapabilitiesResponse(
    val requiresServer: Boolean,
    val supportsTakeout: Boolean,
    val supportsHealthCheck: Boolean,
    val supportsSecretRotation: Boolean,
)

fun ServiceCapabilities.toResponse() =
    ServiceCapabilitiesResponse(
        requiresServer = requiresServer,
        supportsTakeout = supportsTakeout,
        supportsHealthCheck = supportsHealthCheck,
        supportsSecretRotation = supportsSecretRotation,
    )
