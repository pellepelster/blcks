package de.solidblocks.cloud.controller.testsupport

import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import de.solidblocks.cloud.model.tenants.TenantEntity
import java.util.UUID

/**
 * The principal the filter chain hands a controller once it decoded a bearer token, for a test that
 * calls controllers directly. It skips the decoder and
 * [de.solidblocks.cloud.backend.security.SolidblocksJwtAuthenticationConverter], so such a test
 * covers what the controller does with an identity, not how it was established; see
 * `IntegrationAuth` for a real signed token.
 *
 * [subject] defaults to a fresh one; pass it when the user row and the token have to agree.
 */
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
