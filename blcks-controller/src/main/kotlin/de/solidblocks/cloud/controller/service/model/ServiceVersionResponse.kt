package de.solidblocks.cloud.controller.service.model

import java.time.Instant

data class ServiceVersionResponse(
    val version: Int,
    val timestamp: Instant,
)
