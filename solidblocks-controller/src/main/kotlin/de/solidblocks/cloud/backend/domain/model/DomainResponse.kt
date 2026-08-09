package de.solidblocks.cloud.backend.domain.model

import java.time.Instant

data class DomainResponse(
    val id: String,
    val name: String,
    val status: String,
    val health: String,
    val created: Instant,
    val updated: Instant?,
)
