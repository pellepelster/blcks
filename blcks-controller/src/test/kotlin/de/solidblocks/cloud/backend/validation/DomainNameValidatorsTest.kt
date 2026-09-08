package de.solidblocks.cloud.backend.validation

import de.solidblocks.base.ErrorCodes
import de.solidblocks.cloud.controller.utils.validateDomainName
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class DomainNameValidatorsTest {
    private fun codes(name: String) = validateDomainName(name).map { it.code }

    @Test
    fun `accepts well-formed domain names`() {
        validateDomainName("example.com").shouldBeEmpty()
        validateDomainName("sub.example.com").shouldBeEmpty()
        validateDomainName("xn--bcher-kva.example").shouldBeEmpty()
        validateDomainName("a-b.c0.de").shouldBeEmpty()
    }

    @Test
    fun `rejects a blank name`() {
        codes("") shouldBe listOf(ErrorCodes.REQUIRED)
        codes("   ") shouldBe listOf(ErrorCodes.REQUIRED)
    }

    @Test
    fun `rejects a too-long name`() {
        codes("${"${"a".repeat(61)}.".repeat(5)}com").first() shouldBe ErrorCodes.MAX_LENGTH
    }

    @Test
    fun `rejects names that are not rfc conformant domains`() {
        codes("example") shouldBe listOf(ErrorCodes.PATTERN)
        codes("Example.com") shouldBe listOf(ErrorCodes.PATTERN)
        codes("-example.com") shouldBe listOf(ErrorCodes.PATTERN)
        codes("example-.com") shouldBe listOf(ErrorCodes.PATTERN)
        codes("exa_mple.com") shouldBe listOf(ErrorCodes.PATTERN)
        codes("example..com") shouldBe listOf(ErrorCodes.PATTERN)
        codes("example.com.") shouldBe listOf(ErrorCodes.PATTERN)
        codes("${"a".repeat(64)}.com") shouldBe listOf(ErrorCodes.PATTERN)
    }
}
