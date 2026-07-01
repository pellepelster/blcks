package de.solidblocks.cloud.backend.service.model

import java.time.Instant

data class ServiceVersionResponse(
    val version: Int,
    val timestamp: Instant,
)
