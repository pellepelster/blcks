package de.solidblocks.backend.service

import de.solidblocks.backend.service.model.ConfigurationOption
import de.solidblocks.backend.service.model.ConfigurationOptionContainer
import de.solidblocks.backend.service.model.ConfigurationOptionContainerType
import de.solidblocks.backend.service.model.ConfigurationOptionTabContainer
import de.solidblocks.backend.service.model.ConfigurationWizardStep
import de.solidblocks.backend.service.model.CustomConfigurationOption
import de.solidblocks.backend.service.model.ServiceFrontendConfiguration
import de.solidblocks.backend.service.model.TextConfigurationOption
import de.solidblocks.backend.validation.nameValidators
import jakarta.annotation.PostConstruct
import org.springframework.stereotype.Component

/**
 * Aggregates all [ServiceManager] beans and validates their types on startup.
 *
 * Every create wizard and editor must expose the required `name` option at the root of the
 * produced json. Rather than relying on each service to declare it, the registry injects a standard
 * leading step (create wizard) and tab (editor) holding the required options — for now only
 * `name`. Both the step/tab and its container are layout-only (no `attribute`), so the injected
 * `name` option lands at the json root, where the promoted `name` value is read from.
 */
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

    private fun standardCreateStep() =
        ConfigurationWizardStep(
            id = STANDARD_SECTION_ID,
            title = "General",
            children =
                listOf(
                    standardContainer(
                        listOf(
                            nameOption(),
                            CustomConfigurationOption("links", title = "Network Links", type = "service-link"),
                        ),
                    ),
                ),
        )

    private fun standardEditorTab() =
        ConfigurationOptionTabContainer(
            id = STANDARD_SECTION_ID,
            title = "General",
            children = listOf(standardContainer(listOf(nameOption()))),
        )

    companion object {
        /** id of the injected leading step/tab holding the required attributes; must be unique among service section ids */
        const val STANDARD_SECTION_ID = "basics"
    }
}
