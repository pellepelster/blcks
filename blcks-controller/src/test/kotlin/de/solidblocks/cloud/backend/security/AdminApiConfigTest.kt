package de.solidblocks.cloud.backend.security

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.yaml.snakeyaml.Yaml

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

    /**
     * A deployed environment hands the token over in this variable, and nothing else in the
     * repository reads the property - so the declaration looks unused and has been dropped once
     * already. Without it the controller generates a token nobody knows and rejects every admin
     * call, which is only visible as a warning in its log.
     */
    @Test
    fun `the shipped configuration takes the admin token from the environment`() {
        val configuration =
            Yaml().load<Map<String, Any>>(
                AdminApiConfigTest::class.java.getResourceAsStream("/application.yml")!!,
            )

        @Suppress("UNCHECKED_CAST")
        val admin = (configuration["solidblocks"] as Map<String, Any>)["admin"] as Map<String, Any>
        admin["token"] shouldBe "\${BLCKS_ADMIN_TOKEN:}"
    }
}
