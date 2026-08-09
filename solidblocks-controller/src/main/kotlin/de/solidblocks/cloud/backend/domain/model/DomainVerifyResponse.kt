package de.solidblocks.cloud.backend.domain.model

data class DomainVerifyResponse(
    /** IP addresses the domain's DNS records must point to. */
    val ipAddresses: List<String>,
    /** Latest DNS verification result (the domain's health). */
    val health: String,
)
