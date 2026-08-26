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
    fun `states the logging switch either way, so turning it off reaches the machine`() {
        JavaServiceRole("abc123", jar = jar).vars shouldContain
            ("java_service_structured_logging" to "false")
        JavaServiceRole("abc123", jar = jar, structuredLogging = true).vars shouldContain
            ("java_service_structured_logging" to "true")
    }
}
