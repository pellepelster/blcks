package de.solidblocks.cloud.backend.service

import de.solidblocks.cloud.backend.service.model.ConfigurationOptionContainer
import de.solidblocks.cloud.backend.service.model.ConfigurationOptionContainerType
import de.solidblocks.cloud.backend.service.model.ServiceFrontendConfiguration
import de.solidblocks.cloud.backend.service.model.ServiceFrontendConfigurationCreateWizard
import de.solidblocks.cloud.backend.service.model.ServiceFrontendConfigurationEditor
import de.solidblocks.cloud.backend.service.model.TextConfigurationOption
import org.springframework.stereotype.Component

/**
 * Java Spring services, which are made of nothing but their name: the create wizard is the
 * registry's standard "General" step and the editor shows that (immutable) name back. There is
 * consequently nothing to validate, overlay or roll out on create - unlike [PagesService], a new
 * one gets no deployment until one is created for it explicitly.
 */
@Component
class JavaSpringService : ServiceManager {
    override val type = TYPE

    override val frontendConfiguration =
        ServiceFrontendConfiguration(
            type,
            // no extra steps: the registry's standard "General" step (required name)
            // is the whole create dialog
            ServiceFrontendConfigurationCreateWizard("Java Spring", emptyList()),
            ServiceFrontendConfigurationEditor(
                "Java Spring",
                listOf(
                    ConfigurationOptionContainer(
                        id = "general",
                        type = ConfigurationOptionContainerType.vertical,
                        title = "General",
                        options = listOf(TextConfigurationOption("name", title = "Name", readonly = true)),
                    ),
                ),
            ),
        )

    companion object {
        const val TYPE = "java-spring"
    }
}
