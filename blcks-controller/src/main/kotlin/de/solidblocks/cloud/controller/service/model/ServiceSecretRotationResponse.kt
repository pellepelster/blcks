package de.solidblocks.cloud.controller.service.model

import de.solidblocks.cloud.controller.service.ServiceService

data class ServiceSecretRotationResponse(
    val version: Int,
    val secrets: Int,
)

fun ServiceService.SecretRotation.toResponse() = ServiceSecretRotationResponse(version = version, secrets = secrets)
