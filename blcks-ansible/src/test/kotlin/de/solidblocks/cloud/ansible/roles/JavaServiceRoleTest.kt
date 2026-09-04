package de.solidblocks.cloud.ansible.roles

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.maps.shouldContain
import io.kotest.matchers.maps.shouldContainKey
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream

class JavaServiceRoleTest {
    private val jar = RoleFile("service.jar") { ByteArrayInputStream(ByteArray(0)) }
    private val zip = RoleFile("service.zip") { ByteArrayInputStream(ByteArray(0)) }

    @Test
    fun `passes the id and hands the application over as a file`() {
        val role = JavaServiceRole("abc123", jar = jar)

        role.vars shouldContain ("java_service_id" to "abc123")
        role.files shouldContainKey "java_service_jar_file"
        role.name shouldBe "blcks.cloud.java_service"
    }

    @Test
    fun `refuses neither or both application formats, and a zip without its start script`() {
        shouldThrow<IllegalArgumentException> { JavaServiceRole("abc123") }
        shouldThrow<IllegalArgumentException> { JavaServiceRole("abc123", jar = jar, zip = zip, zipBin = "bin/app") }
        shouldThrow<IllegalArgumentException> { JavaServiceRole("abc123", zip = zip) }
    }

    @Test
    fun `refuses a start script that would name a file outside the service directory`() {
        // the value goes into ExecStart as it stands
        shouldThrow<IllegalArgumentException> { JavaServiceRole("abc123", zip = zip, zipBin = "/usr/bin/id") }
        shouldThrow<IllegalArgumentException> { JavaServiceRole("abc123", zip = zip, zipBin = "../../usr/bin/id") }
        shouldThrow<IllegalArgumentException> { JavaServiceRole("abc123", zip = zip, zipBin = "dist/../../bin/app") }
        // systemd would read these as a further argument and as a specifier
        shouldThrow<IllegalArgumentException> { JavaServiceRole("abc123", zip = zip, zipBin = "dist/bin/app --flag") }
        shouldThrow<IllegalArgumentException> { JavaServiceRole("abc123", zip = zip, zipBin = "%h/app") }
        shouldThrow<IllegalArgumentException> { JavaServiceRole("abc123", zip = zip, zipBin = "") }

        JavaServiceRole("abc123", zip = zip, zipBin = "dist/bin/my-service").vars shouldContain
            ("java_service_zip_bin" to "dist/bin/my-service")
        JavaServiceRole("abc123", zip = zip, zipBin = "app.sh").vars shouldContain
            ("java_service_zip_bin" to "app.sh")
    }

    @Test
    fun `states the logging switch either way, so turning it off reaches the machine`() {
        JavaServiceRole("abc123", jar = jar).vars shouldContain
            ("java_service_structured_logging" to "false")
        JavaServiceRole("abc123", jar = jar, structuredLogging = true).vars shouldContain
            ("java_service_structured_logging" to "true")
    }

    @Test
    fun `hands the environment over as json, empty included, so a removed variable reaches the machine`() {
        JavaServiceRole("abc123", jar = jar).vars shouldContain ("java_service_environment" to "{}")
        JavaServiceRole(
            "abc123",
            jar = jar,
            environment = mapOf("BLCKS_DB_HOST" to "10.0.0.5", "BLCKS_DB_PORT" to "5432"),
        ).vars shouldContain
            ("java_service_environment" to """{"BLCKS_DB_HOST":"10.0.0.5","BLCKS_DB_PORT":"5432"}""")
    }

    @Test
    fun `states the domain either way, so a service that loses it loses the site with it`() {
        JavaServiceRole("abc123", jar = jar).vars shouldContain ("java_service_domain" to "")

        val served = JavaServiceRole("abc123", jar = jar, domain = "app.default.acme.blcks.de", port = 9000, acmeEmail = "info@blcks.de")
        served.vars shouldContain ("java_service_domain" to "app.default.acme.blcks.de")
        served.vars shouldContain ("java_service_port" to "9000")
        served.vars shouldContain ("java_service_ssl" to "true")
        served.vars shouldContain ("java_service_acme_email" to "info@blcks.de")
    }

    @Test
    fun `serves plain http when ssl is off`() {
        JavaServiceRole("abc123", jar = jar, domain = "app.blcks.local", ssl = false).vars shouldContain
            ("java_service_ssl" to "false")
    }

    @Test
    fun `refuses a domain, a port or an address a caddy site could not carry`() {
        shouldThrow<IllegalArgumentException> { JavaServiceRole("abc123", jar = jar, domain = "not a domain") }
        // a bare label is not a name a certificate can be issued for
        shouldThrow<IllegalArgumentException> { JavaServiceRole("abc123", jar = jar, domain = "app") }
        shouldThrow<IllegalArgumentException> { JavaServiceRole("abc123", jar = jar, domain = "app.blcks.de", port = 0) }
        shouldThrow<IllegalArgumentException> { JavaServiceRole("abc123", jar = jar, domain = "app.blcks.de", port = 70000) }
        shouldThrow<IllegalArgumentException> { JavaServiceRole("abc123", jar = jar, acmeEmail = "not an address") }
    }

    @Test
    fun `refuses an environment variable the unit could not carry`() {
        shouldThrow<IllegalArgumentException> { JavaServiceRole("abc123", jar = jar, environment = mapOf("1BAD" to "x")) }
        shouldThrow<IllegalArgumentException> { JavaServiceRole("abc123", jar = jar, environment = mapOf("KEY" to "a\nb")) }
    }
}
