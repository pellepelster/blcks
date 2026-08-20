package de.solidblocks.cloud.backend.service

import de.solidblocks.cloud.backend.service.model.ConfigurationOption
import de.solidblocks.cloud.backend.service.model.ConfigurationOptionContainer
import de.solidblocks.cloud.backend.service.model.ConfigurationOptionContainerType
import de.solidblocks.cloud.backend.service.model.ConfigurationWizardStep
import de.solidblocks.cloud.backend.service.model.ServiceFrontendConfiguration
import de.solidblocks.cloud.backend.service.model.artifactOptions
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
        // An artifact belongs to a service, and during the create wizard there is none yet, so
        // such an option could only render a control with nowhere to upload to. Fail at startup
        // rather than hand the console a dead field.
        managers.forEach { manager ->
            val wizardArtifacts = manager.frontendConfiguration.create.artifactOptions()
            require(wizardArtifacts.isEmpty()) {
                "service type '${manager.type}' declares artifact option(s) " +
                    "${wizardArtifacts.map { it.attribute }} in its create wizard; artifacts can only be uploaded " +
                    "in the editor, once the service exists"
            }
        }
    }


    fun byType(type: String): ServiceManager? = managersByType[type]

    fun frontendConfigurations(): List<ServiceFrontendConfiguration> = managers.map { withStandardSections(it.frontendConfiguration) }

    // only the create wizard gets a standard leading step; editor tabs are fully manager-defined
    private fun withStandardSections(configuration: ServiceFrontendConfiguration): ServiceFrontendConfiguration =
        configuration.copy(
            create = configuration.create.copy(steps = listOf(standardCreateStep()) + configuration.create.steps),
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
            children = listOf(standardContainer(listOf(nameOption()))),
        )

    companion object {
        const val STANDARD_SECTION_ID = "general"
    }
}
