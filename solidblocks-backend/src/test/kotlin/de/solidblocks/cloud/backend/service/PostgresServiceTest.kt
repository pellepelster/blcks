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
    fun `the version option reads the posted value type-safely as a String`() {
        val configuration = mapOf("version" to "16", "preloadLibraries" to listOf("pgaudit"))

        // statically typed as String? — the option carries its produced value type
        val version: String? = wizard.valueOf(configuration, PostgresService.version)
        version shouldBe "16"

        // multi-select tag option reads back as a List<String>
        val libraries: List<String>? = wizard.valueOf(configuration, PostgresService.preloadLibraries)
        libraries shouldBe listOf("pgaudit")
    }

    @Test
    fun `valueOf returns null for an absent attribute`() {
        wizard.valueOf(emptyMap(), PostgresService.version) shouldBe null
    }

    @Test
    fun `validateOnCreate rejects an unknown version via the choice control`() {
        val errors = service.validateOnCreate("db", mapOf("version" to "9"))
        errors shouldHaveSize 1
        errors.first().field shouldBe "version"
        errors.first().code shouldBe "INVALID_CHOICE"
    }

    @Test
    fun `validateOnCreate flags a missing required version`() {
        val errors = service.validateOnCreate("db", emptyMap())
        errors shouldHaveSize 1
        errors.first().code shouldBe "REQUIRED"
    }

    @Test
    fun `validateOnCreate accepts a known version`() {
        service.validateOnCreate("db", mapOf("version" to "16")).shouldBeEmpty()
    }
}
