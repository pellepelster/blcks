package de.solidblocks.cloud.backend.security

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.yaml.snakeyaml.Yaml
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions

class AdminApiConfigTest {
    @TempDir
    lateinit var tempDir: Path

    private val tokenPath get() = tempDir.resolve("config").resolve("blcks").resolve("admin-api-token")

    private val config get() = AdminApiConfig(tokenPath)

    @Test
    fun `uses the configured token`() {
        val token = config.adminApiToken(SolidblocksAdminConfiguration(token = "configured"))

        token.matches("configured") shouldBe true
    }

    @Test
    fun `writes no token file when a token is configured`() {
        config.adminApiToken(SolidblocksAdminConfiguration(token = "configured"))

        Files.exists(tokenPath) shouldBe false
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
     * The generated token must not go into the log, thus it is written to a file, and only a
     * developer that can read that file can make an admin call.
     */
    @Test
    fun `writes the generated token to the token file`() {
        val token = config.adminApiToken(SolidblocksAdminConfiguration(token = null))

        token.matches(Files.readString(tokenPath)) shouldBe true
    }

    @Test
    fun `gives the token file permissions for the owner only`() {
        config.adminApiToken(SolidblocksAdminConfiguration(token = null))

        PosixFilePermissions.toString(Files.getPosixFilePermissions(tokenPath)) shouldBe "rw-------"
    }

    @Test
    fun `replaces a token file from an earlier start`() {
        config.adminApiToken(SolidblocksAdminConfiguration(token = null))
        val token = config.adminApiToken(SolidblocksAdminConfiguration(token = null))

        token.matches(Files.readString(tokenPath)) shouldBe true
    }

    /** A file that cannot be written must not stop the controller from starting. */
    @Test
    fun `starts with a generated token when the token file cannot be written`() {
        val blocked = tempDir.resolve("blocked")
        Files.createFile(blocked)

        val token =
            AdminApiConfig(
                blocked.resolve("blcks").resolve("admin-api-token"),
            ).adminApiToken(SolidblocksAdminConfiguration(token = null))

        token.matches("") shouldBe false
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
