package de.solidblocks.cloud.backend.security

import de.solidblocks.cloud.model.entities.TenantId
import de.solidblocks.cloud.model.entities.TenantName
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.util.UUID

class SolidblocksJwtPrincipalTest {
    @Test
    fun `tenantNameFromGroups returns the first-level group as the tenant`() {
        SolidblocksJwtPrincipal.tenantNameFromGroups(listOf("/acme")) shouldBe TenantName("acme")
    }

    @Test
    fun `tenantNameFromGroups uses the shared first level across deeper group paths`() {
        SolidblocksJwtPrincipal.tenantNameFromGroups(listOf("/acme/env1", "/acme/rg1", "/acme")) shouldBe TenantName("acme")
    }

    @Test
    fun `tenantNameFromGroups denies access when groups span different tenants`() {
        shouldThrow<IllegalStateException> {
            SolidblocksJwtPrincipal.tenantNameFromGroups(listOf("/acme", "/globex"))
        }
    }

    @Test
    fun `tenantNameFromGroups denies access when there are no groups`() {
        shouldThrow<IllegalStateException> {
            SolidblocksJwtPrincipal.tenantNameFromGroups(emptyList())
        }
    }

    @Test
    fun `construction fails when there are no groups`() {
        shouldThrow<IllegalArgumentException> {
            principal(groups = emptyList())
        }
    }

    @Test
    fun `construction fails when the subject is blank`() {
        shouldThrow<IllegalArgumentException> {
            principal(subject = "")
        }
    }

    @Test
    fun `construction fails when the email is blank`() {
        shouldThrow<IllegalArgumentException> {
            principal(email = "")
        }
    }

    private fun principal(
        subject: String = "sub",
        email: String = "user@example.com",
        groups: List<String> = listOf("/acme"),
    ) = SolidblocksJwtPrincipal(
        subject = subject,
        email = email,
        groups = groups,
        tenant = TenantId(UUID.randomUUID()),
        tenantName = TenantName("acme"),
    )
}
