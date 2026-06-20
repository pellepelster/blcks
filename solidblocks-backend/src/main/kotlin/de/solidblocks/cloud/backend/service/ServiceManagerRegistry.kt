package de.solidblocks.cloud.backend.service

import de.solidblocks.cloud.backend.service.model.ConfigurationOption
import de.solidblocks.cloud.backend.service.model.ConfigurationOptionContainer
import de.solidblocks.cloud.backend.service.model.ConfigurationOptionContainerType
import de.solidblocks.cloud.backend.service.model.ConfigurationOptionTabContainer
import de.solidblocks.cloud.backend.service.model.ConfigurationWizardStep
import de.solidblocks.cloud.backend.service.model.CustomConfigurationOption
import de.solidblocks.cloud.backend.service.model.ServiceFrontendConfiguration
import de.solidblocks.cloud.backend.service.model.TextConfigurationOption
import de.solidblocks.cloud.backend.validation.nameValidators
import jakarta.annotation.PostConstruct
import org.springframework.stereotype.Component

@Component
class ServiceManagerRegistry(
    val managers: List<ServiceManager>,
) {
    private val managersByType: Map<String, ServiceManager> = managers.associateBy { it.type }

    @PostConstruct
    fun validate() {
        require(managers.none { it.type.isBlank() }) {
            "every service manager must declare a non-blank type"
        }
        require(managersByType.size == managers.size) {
            "service manager types must be unique, found ${managers.map { it.type }}"
        }
    }

    fun byType(type: String): ServiceManager? = managersByType[type]

    fun frontendConfigurations(): List<ServiceFrontendConfiguration> = managers.map { withStandardSections(it.frontendConfiguration()) }

    private fun withStandardSections(configuration: ServiceFrontendConfiguration): ServiceFrontendConfiguration =
        configuration.copy(
            create = configuration.create.copy(steps = listOf(standardCreateStep()) + configuration.create.steps),
            editor = configuration.editor.copy(tabs = listOf(standardEditorTab()) + configuration.editor.tabs),
        )

    private fun standardContainer(options: List<ConfigurationOption>) =
        ConfigurationOptionContainer(
            id = STANDARD_SECTION_ID,
            type = ConfigurationOptionContainerType.vertical,
            options = options,
        )

    private fun nameOption() = TextConfigurationOption("name", required = true, validators = nameValidators)

    private fun standardOptions(): List<ConfigurationOption> =
        listOf(
            nameOption(),
            CustomConfigurationOption("links", title = "Network Links", type = "service-links"),
        )

    private fun standardCreateStep() =
        ConfigurationWizardStep(
            id = STANDARD_SECTION_ID,
            title = "General",
            children = listOf(standardContainer(standardOptions())),
        )

    private fun standardEditorTab() =
        ConfigurationOptionTabContainer(
            id = STANDARD_SECTION_ID,
            title = "General",
            children = listOf(standardContainer(standardOptions())),
        )

    companion object {
        const val STANDARD_SECTION_ID = "general"
    }
}
