package de.solidblocks.cloud.controller.admin.model

import de.solidblocks.cloud.model.status.StatusTone
import de.solidblocks.cloud.model.tenants.TenantStatus

data class AdminTenantResponse(
    val name: String,
    val resourceId: String,
    val status: TenantStatus,
    val statusTone: StatusTone,
    val health: String,
)
