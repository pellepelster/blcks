package de.solidblocks.cloud.backend.tenant.model

import java.time.Instant

data class TenantStatusResponse(
    val status: String,
    val health: String,
    val statusTimestamp: Instant?,
    val healthTimestamp: Instant,
)
