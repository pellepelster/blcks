package de.solidblocks.cloud.controller.services.keycloakstandalone

import de.solidblocks.base.ErrorMessage
import de.solidblocks.cloud.controller.service.ServiceManager
import de.solidblocks.cloud.controller.service.model.ConfigurationOptionContainer
import de.solidblocks.cloud.controller.service.model.ConfigurationOptionContainerType
import de.solidblocks.cloud.controller.service.model.ServiceFrontendConfiguration
import de.solidblocks.cloud.controller.service.model.ServiceFrontendConfigurationCreateWizard
import de.solidblocks.cloud.controller.service.model.ServiceFrontendConfigurationEditor
import de.solidblocks.cloud.controller.service.model.TextConfigurationOption
import de.solidblocks.cloud.controller.service.serviceTypeNotAvailable
import de.solidblocks.cloud.model.references.TenantEntityReference
import org.springframework.stereotype.Component

/**
 * A Keycloak instance. The name is chosen on create and is immutable afterwards.
 *
 * Not available for new services yet: every create is refused with `SERVICE_TYPE_NOT_AVAILABLE`.
 */
@Component
class KeycloakStandaloneService : ServiceManager {
    override val type = TYPE

    override val frontendConfiguration =
        ServiceFrontendConfiguration(
            type,
            ServiceFrontendConfigurationCreateWizard(
                "Keycloak",
                emptyList(),
                description = "Managed Keycloak for identity and access management",
            ),
            ServiceFrontendConfigurationEditor(
                "Keycloak",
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

    override fun validateOnCreate(
        tenant: TenantEntityReference,
        name: String,
        configuration: Map<String, Any>,
    ): List<ErrorMessage> = listOf(serviceTypeNotAvailable())

    companion object {
        const val TYPE = "keycloak-standalone"
    }
}
