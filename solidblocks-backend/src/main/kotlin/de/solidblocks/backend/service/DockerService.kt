package de.solidblocks.backend.service

import de.solidblocks.backend.service.model.ConfigurationOptionContainer
import de.solidblocks.backend.service.model.ConfigurationOptionContainerType
import de.solidblocks.backend.service.model.ConfigurationOptionTabContainer
import de.solidblocks.backend.service.model.ConfigurationWizardStep
import de.solidblocks.backend.service.model.CustomConfigurationOption
import de.solidblocks.backend.service.model.KeyValueConfigurationOption
import de.solidblocks.backend.service.model.ServiceFrontendConfiguration
import de.solidblocks.backend.service.model.ServiceFrontendConfigurationCreateWizard
import de.solidblocks.backend.service.model.ServiceFrontendConfigurationEditor
import de.solidblocks.backend.service.model.TextConfigurationOption
import org.springframework.stereotype.Component

@Component
class DockerService : ServiceManager {
    override val type = "docker"

    private val basic =
        ConfigurationOptionContainer(
            id = "basic",
            type = ConfigurationOptionContainerType.vertical,
            options =
                listOf(
                    TextConfigurationOption("image"),
                    KeyValueConfigurationOption("environment", keyLabel = "Name", valueLabel = "Value"),
                    CustomConfigurationOption("linkVars", type = "service-link-variables"),
                ),
        )

    override fun frontendConfiguration() =
        ServiceFrontendConfiguration(
            type,
            ServiceFrontendConfigurationCreateWizard(
                "Docker",
                listOf(
                    ConfigurationWizardStep(
                        id = "general",
                        children = listOf(basic),
                    ),
                ),
            ),
            ServiceFrontendConfigurationEditor(
                "Docker",
                listOf(
                    ConfigurationOptionTabContainer(
                        id = "general",
                        children = listOf(basic),
                    ),
                ),
            ),
        )
}
