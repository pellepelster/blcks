package de.solidblocks.cloud.controller.testsupport

import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import de.solidblocks.cloud.model.tenants.TenantEntity
import java.util.UUID

fun tenantPrincipal(
    tenant: TenantEntity,
    subject: String = UUID.randomUUID().toString(),
    email: String = "actor@blcks.local",
) = SolidblocksJwtPrincipal(
    subject = subject,
    email = email,
    groups = listOf("/${tenant.name.name}"),
    tenant = tenant.id,
    tenantName = tenant.name,
)
