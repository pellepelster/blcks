package de.solidblocks.cloud.backend.service.model

import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class ConfigurationOptionValueTest {
    private val maxConnections = NumberConfigurationOption("maxConnections")
    private val engine =
        ChoiceConfigurationOption.dropdown("engine", listOf(DropdownChoice("PostgreSQL", "postgres")), required = true)

    private fun wizardWith(container: ConfigurationOptionContainer) =
        ServiceFrontendConfigurationCreateWizard(
            "test",
            listOf(ConfigurationWizardStep(id = "step", children = listOf(container))),
        )

    // a container that nests its options under the "tuning" attribute
    private val nested =
        wizardWith(
            ConfigurationOptionContainer(
                id = "tuning",
                type = ConfigurationOptionContainerType.vertical,
                attribute = "tuning",
                options = listOf(maxConnections),
            ),
        )

    private val flat =
        wizardWith(
            ConfigurationOptionContainer(
                id = "tuning",
                type = ConfigurationOptionContainerType.vertical,
                options = listOf(maxConnections),
            ),
        )

    @Test
    fun `valueOf descends the container attribute nesting`() {
        val configuration = mapOf("tuning" to mapOf("maxConnections" to "100"))
        nested.valueOf(configuration, maxConnections) shouldBe "100"
    }

    @Test
    fun `valueOf also resolves a flat (layout-only) option`() {
        flat.valueOf(mapOf("maxConnections" to "50"), maxConnections) shouldBe "50"
    }

    @Test
    fun `valueOf returns null when the nested value is absent`() {
        nested.valueOf(emptyMap(), maxConnections) shouldBe null
    }

    // a required choice option nested under the "db" container attribute
    private val nestedChoice =
        wizardWith(
            ConfigurationOptionContainer(
                id = "db",
                type = ConfigurationOptionContainerType.vertical,
                attribute = "db",
                options = listOf(engine),
            ),
        )

    @Test
    fun `validate descends the nesting and passes a valid value`() {
        nestedChoice.validate(mapOf("db" to mapOf("engine" to "postgres")), engine).shouldBeEmpty()
    }

    @Test
    fun `validate descends the nesting and rejects an invalid value`() {
        nestedChoice.validate(mapOf("db" to mapOf("engine" to "mysql")), engine).first().code shouldBe "INVALID_CHOICE"
    }

    @Test
    fun `validate flags a required option whose nested section is absent`() {
        nestedChoice.validate(emptyMap(), engine).first().code shouldBe "REQUIRED"
    }

    // a text option carrying declarative validators, nested under the "db" container attribute
    private val dbName =
        TextConfigurationOption("name", validators = listOf(RegexValidator("[a-z]+", "letters only")))
    private val nestedText =
        wizardWith(
            ConfigurationOptionContainer(
                id = "db",
                type = ConfigurationOptionContainerType.vertical,
                attribute = "db",
                options = listOf(dbName),
            ),
        )

    @Test
    fun `validate runs declared validators on the resolved nested value`() {
        nestedText.validate(mapOf("db" to mapOf("name" to "DB")), dbName).first().code shouldBe "PATTERN"
        nestedText.validate(mapOf("db" to mapOf("name" to "db")), dbName).shouldBeEmpty()
    }
}
