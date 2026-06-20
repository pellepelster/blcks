package de.solidblocks.cloud.backend.service.model

import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class ValidatorTest {
    @Test
    fun `length validator bounds a string`() {
        val validator = LengthValidator(min = 3, max = 5)
        validator.validate("a", "ab")?.code shouldBe "MIN_LENGTH"
        validator.validate("a", "abcdef")?.code shouldBe "MAX_LENGTH"
        validator.validate("a", "abc").shouldBeNull()
    }

    @Test
    fun `regex validator requires a full match and reports its message`() {
        val validator = RegexValidator("[a-z]+", "letters only")
        validator.validate("a", "abc").shouldBeNull()
        val error = validator.validate("a", "ab1")
        error?.code shouldBe "PATTERN"
        error?.message shouldBe "letters only"
    }

    @Test
    fun `range validator bounds a numeric string`() {
        val validator = RangeValidator(min = 1, max = 100)
        validator.validate("a", "0")?.code shouldBe "MIN"
        validator.validate("a", "101")?.code shouldBe "MAX"
        validator.validate("a", "50").shouldBeNull()
    }

    @Test
    fun `validators skip values of a type they do not apply to`() {
        LengthValidator(min = 3).validate("a", listOf("x")).shouldBeNull()
        RangeValidator(min = 1).validate("a", "not-a-number").shouldBeNull()
    }
}
