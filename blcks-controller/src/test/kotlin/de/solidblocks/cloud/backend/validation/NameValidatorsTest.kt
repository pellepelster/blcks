package de.solidblocks.cloud.backend.validation

import de.solidblocks.base.ErrorCodes
import de.solidblocks.cloud.controller.utils.validateName
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class NameValidatorsTest {
    private fun codes(name: String) = validateName(name).map { it.code }

    @Test
    fun `accepts a well-formed name`() {
        validateName("my-service-1").shouldBeEmpty()
    }

    @Test
    fun `rejects a blank name`() {
        codes("") shouldBe listOf(ErrorCodes.REQUIRED)
        codes("   ") shouldBe listOf(ErrorCodes.REQUIRED)
    }

    @Test
    fun `rejects a too-short name`() {
        codes("ab") shouldBe listOf(ErrorCodes.MIN_LENGTH)
    }

    @Test
    fun `rejects a too-long name`() {
        codes("a".repeat(65)) shouldBe listOf(ErrorCodes.MAX_LENGTH)
    }

    @Test
    fun `rejects uppercase letters and invalid characters`() {
        codes("MyService") shouldBe listOf(ErrorCodes.PATTERN)
        codes("my_service") shouldBe listOf(ErrorCodes.PATTERN)
    }
}
