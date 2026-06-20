package de.solidblocks.cloud.backend.service.model

import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class ConfigurationOptionValidationTest {
    private val version =
        ChoiceConfigurationOption.dropdown(
            "version",
            listOf(DropdownChoice("PostgreSQL 16", "16"), DropdownChoice("PostgreSQL 15", "15")),
            required = true,
        )

    private val libraries =
        ChoiceConfigurationOption.tag(
            "libraries",
            listOf(DropdownChoice("pgaudit", "pgaudit"), DropdownChoice("pg_stat_statements", "pg_stat_statements")),
        )

    @Test
    fun `a valid dropdown choice passes`() {
        version.validate("16").shouldBeEmpty()
    }

    @Test
    fun `an unknown dropdown choice is rejected`() {
        val errors = version.validate("99")
        errors shouldHaveSize 1
        errors.first().code shouldBe "INVALID_CHOICE"
        errors.first().field shouldBe "version"
    }

    @Test
    fun `a missing required value is rejected`() {
        version.validate(null).first().code shouldBe "REQUIRED"
        version.validate("").first().code shouldBe "REQUIRED"
    }

    @Test
    fun `a multi-select flags only the unknown names`() {
        val errors = libraries.validate(listOf("pgaudit", "bogus"))
        errors shouldHaveSize 1
        errors.first().code shouldBe "INVALID_CHOICE"
    }

    @Test
    fun `a non-required text option accepts an empty value`() {
        TextConfigurationOption("image").validate("").shouldBeEmpty()
    }

    @Test
    fun `a required text option rejects a blank value`() {
        TextConfigurationOption("image", required = true).validate("   ").first().code shouldBe "REQUIRED"
    }

    private val name =
        TextConfigurationOption(
            "name",
            validators = listOf(LengthValidator(min = 3), RegexValidator("[a-z]+", "letters only")),
        )

    @Test
    fun `declared validators run on a non-empty value`() {
        name.validate("db").first().code shouldBe "MIN_LENGTH"
        name.validate("DB-name").first().code shouldBe "PATTERN"
        name.validate("database").shouldBeEmpty()
    }

    @Test
    fun `validators are skipped for an empty non-required value`() {
        name.validate("").shouldBeEmpty()
    }
}
