package de.solidblocks.backend.service.model

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class ConfigurationOptionValueTest {
    private val maxConnections = NumberConfigurationOption("maxConnections")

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
    fun `valueIn against the root map misses a value nested under a container attribute`() {
        val configuration = mapOf("tuning" to mapOf("maxConnections" to "100"))
        maxConnections.valueIn(configuration) shouldBe null
    }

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
}
