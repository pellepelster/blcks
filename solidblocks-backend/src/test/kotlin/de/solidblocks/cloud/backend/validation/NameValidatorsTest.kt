package de.solidblocks.cloud.backend.validation

import io.kotest.assertions.throwables.shouldNotThrowAny
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class NameValidatorsTest {
    private fun codes(name: String) = nameErrors(name).map { it.code }

    @Test
    fun `accepts a well-formed name`() {
        nameErrors("my-service-1").shouldBeEmpty()
    }

    @Test
    fun `rejects a blank name`() {
        codes("") shouldBe listOf("MISSING_NAME")
        codes("   ") shouldBe listOf("MISSING_NAME")
    }

    @Test
    fun `rejects a too-short name`() {
        codes("ab") shouldBe listOf("MIN_LENGTH")
    }

    @Test
    fun `rejects a too-long name`() {
        codes("a".repeat(65)) shouldBe listOf("MAX_LENGTH")
    }

    @Test
    fun `rejects uppercase letters and invalid characters`() {
        codes("MyService") shouldBe listOf("PATTERN")
        codes("my_service") shouldBe listOf("PATTERN")
    }

    @Test
    fun `requireValidName throws for an invalid name`() {
        shouldThrow<IllegalArgumentException> { requireValidName("") }
        shouldThrow<IllegalArgumentException> { requireValidName("ab") }
        shouldThrow<IllegalArgumentException> { requireValidName("Invalid_Name") }
    }

    @Test
    fun `requireValidName passes for a valid name`() {
        shouldNotThrowAny { requireValidName("valid-name") }
    }
}
