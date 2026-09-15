package de.solidblocks.cloud.controller.service.model

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import de.solidblocks.base.ErrorCodes
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class ValidatorTest {
    @Test
    fun `required validator rejects null and blank values`() {
        val validator = RequiredValidator()
        validator.validate("a", null)?.code shouldBe ErrorCodes.REQUIRED
        validator.validate("a", "")?.code shouldBe ErrorCodes.REQUIRED
        validator.validate("a", "   ")?.code shouldBe ErrorCodes.REQUIRED
        validator.validate("a", "abc").shouldBeNull()
    }

    @Test
    fun `required validator treats non-string values as present`() {
        RequiredValidator().validate("a", 42).shouldBeNull()
        RequiredValidator().validate("a", listOf<String>()).shouldBeNull()
    }

    @Test
    fun `length validator bounds a string`() {
        val validator = LengthValidator(min = 3, max = 5)
        validator.validate("a", "ab")?.code shouldBe ErrorCodes.MIN_LENGTH
        validator.validate("a", "abcdef")?.code shouldBe ErrorCodes.MAX_LENGTH
        validator.validate("a", "abc").shouldBeNull()
        validator.validate("a", "abcde").shouldBeNull()
    }

    @Test
    fun `regex validator requires a full match and reports its message`() {
        val validator = RegexValidator("[a-z]+", "letters only")
        validator.validate("a", "abc").shouldBeNull()
        val error = validator.validate("a", "ab1")
        error?.code shouldBe ErrorCodes.PATTERN
        error?.message shouldBe "letters only"
    }

    @Test
    fun `regex validator serializes the pattern text and not its compiled form`() {
        val validator = RegexValidator("[a-z]+", "letters only")
        validator.validate("a", "abc").shouldBeNull()

        val json = jacksonObjectMapper().readTree(jacksonObjectMapper().writeValueAsString(validator))
        json.fieldNames().asSequence().toSet() shouldBe setOf("type", "pattern", "message")
        json["pattern"].asText() shouldBe "[a-z]+"
    }

    @Test
    fun `range validator bounds a numeric string`() {
        val validator = RangeValidator(min = 1, max = 100)
        validator.validate("a", "0")?.code shouldBe ErrorCodes.MIN
        validator.validate("a", "101")?.code shouldBe ErrorCodes.MAX
        validator.validate("a", "1").shouldBeNull()
        validator.validate("a", "50").shouldBeNull()
        validator.validate("a", "100").shouldBeNull()
    }

    /** A json number lands here as one; a port of 70000 is out of range however it was typed. */
    @Test
    fun `range validator bounds a number as well as a numeric string`() {
        val validator = RangeValidator(min = 1, max = 65535)
        validator.validate("a", 0)?.code shouldBe ErrorCodes.MIN
        validator.validate("a", 70000)?.code shouldBe ErrorCodes.MAX
        validator.validate("a", 70000L)?.code shouldBe ErrorCodes.MAX
        validator.validate("a", 8080).shouldBeNull()
        validator.validate("a", " 8080 ").shouldBeNull()
    }

    @Test
    fun `range validator reports a value that is no number at all`() {
        RangeValidator(min = 1).validate("a", "not-a-number")?.code shouldBe ErrorCodes.INVALID_VALUE
        RangeValidator(min = 1).validate("a", listOf(1))?.code shouldBe ErrorCodes.INVALID_VALUE
    }

    @Test
    fun `range validator leaves an absent value to the required validator`() {
        RangeValidator(min = 1).validate("a", null).shouldBeNull()
        RangeValidator(min = 1).validate("a", "").shouldBeNull()
        RangeValidator(min = 1).validate("a", "  ").shouldBeNull()
    }

    @Test
    fun `validators skip values of a type they do not apply to`() {
        LengthValidator(min = 3).validate("a", listOf("x")).shouldBeNull()
        RegexValidator("[a-z]+", "letters only").validate("a", 42).shouldBeNull()
    }

    @Test
    fun `validator list collects all errors`() {
        val validators = listOf(LengthValidator(min = 3), RegexValidator("[a-z]+", "letters only"))
        validators.validate("a", "A").map { it.code } shouldBe listOf(ErrorCodes.MIN_LENGTH, ErrorCodes.PATTERN)
    }

    @Test
    fun `validator list aborts after a failed abort-on-error validator`() {
        val validators = listOf(RequiredValidator(), LengthValidator(min = 3), RegexValidator("[a-z]+", "letters only"))
        validators.validate("a", "").map { it.code } shouldBe listOf(ErrorCodes.REQUIRED)
    }

    @Test
    fun `validator list continues past a passing abort-on-error validator`() {
        val validators = listOf(RequiredValidator(), LengthValidator(min = 3), RegexValidator("[a-z]+", "letters only"))
        validators.validate("a", "ab").map { it.code } shouldBe listOf(ErrorCodes.MIN_LENGTH)
    }
}
