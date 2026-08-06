package de.solidblocks.cloud.backend.service

import de.solidblocks.cloud.backend.service.model.valueOf
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class PostgresServiceTest {
    private val service = PostgresService()
    private val wizard = service.frontendConfiguration().create

    @Test
    fun `the version and networkAccess options read the posted values type-safely as Strings`() {
        val configuration = mapOf("version" to "16", "networkAccess" to "mtls")

        // statically typed as String? — the option carries its produced value type
        val version: String? = wizard.valueOf(configuration, PostgresService.version)
        version shouldBe "16"

        val networkAccess: String? = wizard.valueOf(configuration, PostgresService.networkAccess)
        networkAccess shouldBe "mtls"
    }

    @Test
    fun `valueOf returns null for an absent attribute`() {
        wizard.valueOf(emptyMap(), PostgresService.version) shouldBe null
    }

    @Test
    fun `validateOnCreate rejects an unknown version via the choice control`() {
        val errors = service.validateOnCreate("db", mapOf("version" to "9", "networkAccess" to "mtls"))
        errors shouldHaveSize 1
        errors.first().field shouldBe "version"
        errors.first().code shouldBe "INVALID_CHOICE"
    }

    @Test
    fun `validateOnCreate flags all missing required options`() {
        val errors = service.validateOnCreate("db", emptyMap())
        errors shouldHaveSize 2
        errors.map { it.code }.toSet() shouldBe setOf("REQUIRED")
        errors.map { it.field } shouldBe listOf("version", "networkAccess")
    }

    @Test
    fun `validateOnCreate flags a missing networkAccess`() {
        val errors = service.validateOnCreate("db", mapOf("version" to "16"))
        errors shouldHaveSize 1
        errors.first().field shouldBe "networkAccess"
        errors.first().code shouldBe "REQUIRED"
    }

    @Test
    fun `validateOnCreate rejects an unknown networkAccess`() {
        val errors = service.validateOnCreate("db", mapOf("version" to "16", "networkAccess" to "vpn"))
        errors shouldHaveSize 1
        errors.first().field shouldBe "networkAccess"
        errors.first().code shouldBe "INVALID_CHOICE"
    }

    @Test
    fun `validateOnCreate accepts a valid configuration`() {
        service.validateOnCreate("db", mapOf("version" to "16", "networkAccess" to "wireguard")).shouldBeEmpty()
    }
}
