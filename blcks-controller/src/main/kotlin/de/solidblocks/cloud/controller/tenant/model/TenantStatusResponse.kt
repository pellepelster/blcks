package de.solidblocks.cloud.controller.tenant.model

import de.solidblocks.cloud.model.status.StatusTone
import de.solidblocks.cloud.model.tenants.TenantStatus
import java.time.Instant

data class TenantStatusResponse(
    val status: TenantStatus,
    val statusTone: StatusTone,
    val health: String,
    val statusTimestamp: Instant?,
    val healthTimestamp: Instant,
)
