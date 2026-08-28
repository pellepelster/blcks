package de.solidblocks.cloud.controller.service.model

import de.solidblocks.base.ErrorCodes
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
        nestedChoice.validate(mapOf("db" to mapOf("engine" to "mysql")), engine).first().code shouldBe ErrorCodes.INVALID_CHOICE
    }

    @Test
    fun `validate flags a required option whose nested section is absent`() {
        nestedChoice.validate(emptyMap(), engine).first().code shouldBe ErrorCodes.REQUIRED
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
        nestedText.validate(mapOf("db" to mapOf("name" to "DB")), dbName).first().code shouldBe ErrorCodes.PATTERN
        nestedText.validate(mapOf("db" to mapOf("name" to "db")), dbName).shouldBeEmpty()
    }

    // a typed key/value option and a boolean option nested under the "settings" container attribute
    private val flags =
        TypedKeyValueConfigurationOption("flags", keys = listOf(BooleanConfigurationOption("debug")))
    private val tls = BooleanConfigurationOption("tls")
    private val nestedTyped =
        wizardWith(
            ConfigurationOptionContainer(
                id = "settings",
                type = ConfigurationOptionContainerType.vertical,
                attribute = "settings",
                options = listOf(flags, tls),
            ),
        )

    @Test
    fun `valueOf resolves a typed key value map and a boolean`() {
        val configuration = mapOf("settings" to mapOf("flags" to mapOf("debug" to true), "tls" to false))
        nestedTyped.valueOf(configuration, flags) shouldBe mapOf("debug" to true)
        nestedTyped.valueOf(configuration, tls) shouldBe false
    }
}
