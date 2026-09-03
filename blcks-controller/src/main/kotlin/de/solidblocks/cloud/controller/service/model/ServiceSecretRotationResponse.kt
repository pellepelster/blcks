package de.solidblocks.cloud.controller.service.model

import de.solidblocks.cloud.controller.service.ServiceService

/**
 * What a rotation did. The version is the point of the answer: it is what the console tells the
 * reader to deploy, because the secrets only reach the machine with the deployment of that version
 * (ADR 0005).
 */
data class ServiceSecretRotationResponse(
    /** The configuration version that carries the new secrets. */
    val version: Int,
    /** How many secrets were rotated. */
    val secrets: Int,
)

fun ServiceService.SecretRotation.toResponse() = ServiceSecretRotationResponse(version = version, secrets = secrets)
