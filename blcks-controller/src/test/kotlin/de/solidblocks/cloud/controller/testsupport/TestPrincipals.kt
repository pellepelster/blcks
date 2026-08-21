package de.solidblocks.cloud.controller.testsupport

import de.solidblocks.cloud.backend.security.SolidblocksJwtPrincipal
import de.solidblocks.cloud.model.tenants.TenantEntity
import java.util.UUID

/**
 * The principal the filter chain hands a controller once it has decoded a bearer token, for tests
 * that call controllers directly. Building it here skips the decoder and
 * [de.solidblocks.cloud.backend.security.SolidblocksJwtAuthenticationConverter], so a test using it
 * covers what the controller does with an identity, never how that identity was established - see
 * `IntegrationAuth` for the variant that mints a real signed token instead.
 *
 * [subject] defaults to a fresh one; pass it when the test needs the user row and the token to
 * agree, which is what the converter checks.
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
