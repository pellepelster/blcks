package de.solidblocks.cloud.backend.service

import de.solidblocks.cloud.backend.service.model.ConfigurationOptionContainer
import de.solidblocks.cloud.backend.service.model.ConfigurationOptionContainerType
import de.solidblocks.cloud.backend.service.model.ConfigurationOptionTabContainer
import de.solidblocks.cloud.backend.service.model.ConfigurationWizardStep
import de.solidblocks.cloud.backend.service.model.KeyValueConfigurationOption
import de.solidblocks.cloud.backend.service.model.ServiceFrontendConfiguration
import de.solidblocks.cloud.backend.service.model.ServiceFrontendConfigurationCreateWizard
import de.solidblocks.cloud.backend.service.model.ServiceFrontendConfigurationEditor
import de.solidblocks.cloud.backend.service.model.TextConfigurationOption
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
