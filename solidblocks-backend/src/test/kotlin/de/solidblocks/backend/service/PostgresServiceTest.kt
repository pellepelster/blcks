package de.solidblocks.backend.service

import de.solidblocks.backend.service.model.getValue
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class PostgresServiceTest {
    private val service = PostgresService()

    @Test
    fun `the version option reads the posted value type-safely as a String`() {
        val configuration = mapOf("version" to "16", "preloadLibraries" to listOf("pgaudit"))

        // statically typed as String? — the option carries its produced value type
        val version: String? = PostgresService.version.valueIn(configuration)
        version shouldBe "16"
        getValue(configuration, PostgresService.version) shouldBe "16"

        // multi-select tag option reads back as a List<String>
        val libraries: List<String>? = PostgresService.preloadLibraries.valueIn(configuration)
        libraries shouldBe listOf("pgaudit")
    }

    @Test
    fun `valueIn returns null for an absent attribute`() {
        PostgresService.version.valueIn(emptyMap()) shouldBe null
    }

    @Test
    fun `validateOnCreate rejects an unknown version`() {
        val errors = service.validateOnCreate("db", mapOf("version" to "9"))
        errors shouldHaveSize 1
        errors.first().field shouldBe "version"
    }

    @Test
    fun `validateOnCreate accepts a known version`() {
        service.validateOnCreate("db", mapOf("version" to "16")).shouldBeEmpty()
    }
}
