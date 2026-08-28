package de.solidblocks.cloud.controller.service.model

import de.solidblocks.cloud.model.services.ServiceStatus
import de.solidblocks.cloud.model.status.StatusTone
import java.time.Instant

data class ServiceStatusResponse(
    val status: ServiceStatus,
    val statusTone: StatusTone,
    val health: String,
    val statusTimestamp: Instant?,
    val healthTimestamp: Instant,
)
