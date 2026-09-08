package de.solidblocks.cloud.controller.admin.model

import de.solidblocks.cloud.model.status.StatusTone
import de.solidblocks.cloud.model.tenants.TenantEntity
import de.solidblocks.cloud.model.tenants.TenantStatus

data class AdminTenantResponse(
    val name: String,
    val resourceId: String,
    val status: TenantStatus,
    val statusTone: StatusTone,
    val health: String,
)

fun TenantEntity.toResponse() =
    AdminTenantResponse(
        name = name.name,
        resourceId = resourceId.id,
        status = status.status,
        statusTone = status.status.tone,
        health = health.status.name,
    )
