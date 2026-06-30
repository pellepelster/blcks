package de.solidblocks.cloud.backend.security

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class AdminApiConfigTest {
    private val config = AdminApiConfig()

    @Test
    fun `uses the configured token`() {
        val token = config.adminApiToken(SolidblocksAdminConfiguration(token = "configured"))

        token.matches("configured") shouldBe true
    }

    @Test
    fun `generates a token when none is configured`() {
        val token = config.adminApiToken(SolidblocksAdminConfiguration(token = null))

        token.matches("") shouldBe false
    }

    @Test
    fun `generates a token when the configured token is blank`() {
        val token = config.adminApiToken(SolidblocksAdminConfiguration(token = "  "))

        token.matches("  ") shouldBe false
    }
}
