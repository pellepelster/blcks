package de.solidblocks.backend.security

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class SolidblocksPrincipalTest {
    @Test
    fun `getTenant returns the first-level group as the tenant`() {
        principal("/acme").getTenant() shouldBe "acme"
    }

    @Test
    fun `getTenant uses the shared first level across deeper group paths`() {
        principal("/acme/env1", "/acme/rg1", "/acme").getTenant() shouldBe "acme"
    }

    @Test
    fun `getTenant denies access when groups span different tenants`() {
        shouldThrow<IllegalStateException> {
            principal("/acme", "/globex").getTenant()
        }
    }

    @Test
    fun `construction fails when there are no groups`() {
        shouldThrow<IllegalArgumentException> {
            SolidblocksPrincipal(subject = "sub", email = "user@example.com", groups = emptyList())
        }
    }

    @Test
    fun `construction fails when the subject is blank`() {
        shouldThrow<IllegalArgumentException> {
            SolidblocksPrincipal(subject = "", email = "user@example.com", groups = listOf("/acme"))
        }
    }

    @Test
    fun `construction fails when the email is blank`() {
        shouldThrow<IllegalArgumentException> {
            SolidblocksPrincipal(subject = "sub", email = "", groups = listOf("/acme"))
        }
    }

    private fun principal(vararg groups: String) =
        SolidblocksPrincipal(subject = "sub", email = "user@example.com", groups = groups.toList())
}
