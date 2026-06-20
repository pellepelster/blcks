package de.solidblocks.cloud.backend.service

import de.solidblocks.cloud.backend.service.model.ConfigurationOptionContainer
import de.solidblocks.cloud.backend.service.model.ConfigurationOptionContainerType
import de.solidblocks.cloud.backend.service.model.ConfigurationOptionTabContainer
import de.solidblocks.cloud.backend.service.model.ConfigurationWizardStep
import de.solidblocks.cloud.backend.service.model.ServiceFrontendConfiguration
import de.solidblocks.cloud.backend.service.model.ServiceFrontendConfigurationCreateWizard
import de.solidblocks.cloud.backend.service.model.ServiceFrontendConfigurationEditor
import de.solidblocks.cloud.backend.service.model.TextConfigurationOption
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test

class ServiceManagerRegistryTest {
    private fun manager(
        type: String,
        configuration: ServiceFrontendConfiguration = config(type),
    ) = object : ServiceManager {
        override val type = type

        override fun frontendConfiguration() = configuration
    }

    private fun config(type: String) =
        ServiceFrontendConfiguration(
            type,
            ServiceFrontendConfigurationCreateWizard("Example", listOf(serviceStep())),
            ServiceFrontendConfigurationEditor("Example", listOf(serviceTab())),
        )

    private fun serviceStep() =
        ConfigurationWizardStep(
            id = "step",
            children =
                listOf(
                    ConfigurationOptionContainer(
                        id = "basic",
                        type = ConfigurationOptionContainerType.vertical,
                        options = listOf(TextConfigurationOption("image")),
                    ),
                ),
        )

    private fun serviceTab() =
        ConfigurationOptionTabContainer(
            id = "tab",
            children =
                listOf(
                    ConfigurationOptionContainer(
                        id = "basic",
                        type = ConfigurationOptionContainerType.vertical,
                        options = listOf(TextConfigurationOption("image")),
                    ),
                ),
        )

    @Test
    fun `frontendConfigurations prepends a standard step and tab with name and links`() {
        val registry = ServiceManagerRegistry(listOf(manager("example")))

        val configuration = registry.frontendConfigurations().single()

        val firstStep = configuration.create.steps.first()
        firstStep.id shouldBe ServiceManagerRegistry.STANDARD_SECTION_ID
        firstStep.attribute.shouldBeNull()
        val stepContainer = firstStep.children.single()
        stepContainer.attribute.shouldBeNull()
        stepContainer.options.map { it.attribute } shouldBe listOf("name", "links")
        stepContainer.options.first { it.attribute == "links" }.type shouldBe "service-links"

        val firstTab = configuration.editor.tabs.first()
        firstTab.id shouldBe ServiceManagerRegistry.STANDARD_SECTION_ID
        firstTab.attribute.shouldBeNull()
        val tabContainer = firstTab.children.single()
        tabContainer.attribute.shouldBeNull()
        tabContainer.options.map { it.attribute } shouldBe listOf("name", "links")
        tabContainer.options.first { it.attribute == "links" }.type shouldBe "service-links"

        configuration.create.steps
            .drop(1)
            .single()
            .id shouldBe "step"
        configuration.editor.tabs
            .drop(1)
            .single()
            .id shouldBe "tab"
    }

    @Test
    fun `validate rejects duplicate service types`() {
        val registry = ServiceManagerRegistry(listOf(manager("dup"), manager("dup")))

        val exception = shouldThrow<IllegalArgumentException> { registry.validate() }
        exception.message shouldContain "types must be unique"
    }

    @Test
    fun `validate rejects a blank service type`() {
        val registry = ServiceManagerRegistry(listOf(manager("")))

        val exception = shouldThrow<IllegalArgumentException> { registry.validate() }
        exception.message shouldContain "non-blank type"
    }

    @Test
    fun `byType resolves the manager for a known type and is null otherwise`() {
        val docker = manager("docker")
        val registry = ServiceManagerRegistry(listOf(docker))

        registry.byType("docker") shouldBe docker
        registry.byType("unknown").shouldBeNull()
    }

    @Test
    fun `frontendConfigurations exposes every manager's configuration`() {
        val registry = ServiceManagerRegistry(listOf(manager("a"), manager("b")))

        registry.frontendConfigurations().size shouldBe 2
    }
}
