package de.solidblocks.cloud.controller.service

import de.solidblocks.cloud.controller.service.model.ConfigurationOption
import de.solidblocks.cloud.controller.service.model.ConfigurationOptionContainer
import de.solidblocks.cloud.controller.service.model.ConfigurationOptionContainerType
import de.solidblocks.cloud.controller.service.model.ConfigurationWizardStep
import de.solidblocks.cloud.controller.service.model.ServiceFrontendConfiguration
import de.solidblocks.cloud.controller.service.model.TextConfigurationOption
import de.solidblocks.cloud.controller.service.model.artifactOptions
import de.solidblocks.cloud.controller.utils.nameValidators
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

    /**
     * What the type can do. A type no manager is registered for answers
     * [ServiceCapabilities.UNKNOWN_TYPE], so the one place that decides what an unknown type may
     * do is here rather than at each of the callers reading a manager that might be null.
     */
    fun capabilities(type: String): ServiceCapabilities =
        byType(type)?.let {
            ServiceCapabilities(it.requiresServer, it.supportsTakeout, it.supportsHealthCheck, it.supportsSecretRotation)
        }
            ?: ServiceCapabilities.UNKNOWN_TYPE

    fun frontendConfigurations(): List<ServiceFrontendConfiguration> = managers.map { withStandardSections(it.frontendConfiguration) }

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
