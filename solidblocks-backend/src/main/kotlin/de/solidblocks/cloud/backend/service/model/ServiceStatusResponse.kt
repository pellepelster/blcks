package de.solidblocks.cloud.backend.service.model

import java.time.Instant

data class ServiceStatusResponse(
    val status: String,
    val health: String,
    val statusTimestamp: Instant?,
    val healthTimestamp: Instant,
)
