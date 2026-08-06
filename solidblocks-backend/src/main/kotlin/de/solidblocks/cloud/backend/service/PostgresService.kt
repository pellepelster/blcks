package de.solidblocks.cloud.backend.service

import de.solidblocks.base.ErrorMessage
import de.solidblocks.cloud.backend.service.model.ChoiceConfigurationOption
import de.solidblocks.cloud.backend.service.model.ConfigurationOptionContainer
import de.solidblocks.cloud.backend.service.model.ConfigurationOptionContainerType
import de.solidblocks.cloud.backend.service.model.ConfigurationOptionTabContainer
import de.solidblocks.cloud.backend.service.model.ConfigurationWizardStep
import de.solidblocks.cloud.backend.service.model.DropdownChoice
import de.solidblocks.cloud.backend.service.model.LinkVariable
import de.solidblocks.cloud.backend.service.model.ServiceFrontendConfiguration
import de.solidblocks.cloud.backend.service.model.ServiceFrontendConfigurationCreateWizard
import de.solidblocks.cloud.backend.service.model.ServiceFrontendConfigurationEditor
import de.solidblocks.cloud.backend.service.model.TextConfigurationOption
import de.solidblocks.cloud.backend.service.model.validate
import org.springframework.stereotype.Component

@Component
class PostgresService : ServiceManager {
    override val type = "postgresql"

    private val general =
        ConfigurationOptionContainer(
            id = "general",
            type = ConfigurationOptionContainerType.vertical,
            options = listOf(version),
        )

    override fun frontendConfiguration(): ServiceFrontendConfiguration =
        ServiceFrontendConfiguration(
            type,
            ServiceFrontendConfigurationCreateWizard(
                "PostgreSQL",
                listOf(
                    ConfigurationWizardStep(
                        id = "version",
                        description = "Pick the PostgreSQL major version this instance will run.",
                        children = listOf(general),
                    ),
                    ConfigurationWizardStep(
                        id = "connectivity",
                        description = "Choose how this instance is reachable on the network.",
                        children =
                            listOf(
                                ConfigurationOptionContainer(
                                    id = "connectivity",
                                    type = ConfigurationOptionContainerType.vertical,
                                    options = listOf(networkAccess),
                                ),
                            ),
                    ),
                ),
            ),
            ServiceFrontendConfigurationEditor(
                "PostgreSQL",
                listOf(
                    ConfigurationOptionTabContainer(
                        id = "general",
                        title = "General",
                        children =
                            listOf(
                                ConfigurationOptionContainer(
                                    id = "general",
                                    type = ConfigurationOptionContainerType.vertical,
                                    options =
                                        listOf(
                                            TextConfigurationOption("name", title = "Name", readonly = true),
                                            ChoiceConfigurationOption.dropdown(
                                                "version",
                                                version.choices,
                                                title = "Major version",
                                                description = "The engine version; it cannot be changed after the instance is created.",
                                                readonly = true,
                                            ),
                                        ),
                                ),
                            ),
                    ),
                ),
            ),
        )

    override fun validateOnCreate(
        name: String,
        configuration: Map<String, Any>,
    ): List<ErrorMessage> {
        val wizard = frontendConfiguration().create
        return wizard.validate(configuration, version) + wizard.validate(configuration, networkAccess)
    }

    override fun linkVariables(consumerType: String): List<LinkVariable> =
        listOf(
            LinkVariable("host", "Database host"),
            LinkVariable("port", "Database port"),
            LinkVariable("database", "Database name"),
            LinkVariable("username", "Database user"),
            LinkVariable("password", "Database password"),
        )

    companion object {
        val version =
            ChoiceConfigurationOption.dropdown(
                "version",
                listOf(
                    DropdownChoice("PostgreSQL 16", "16"),
                    DropdownChoice("PostgreSQL 15", "15"),
                    DropdownChoice("PostgreSQL 14", "14"),
                ),
                required = true,
                title = "Major version",
                description = "The engine version; it cannot be changed after the instance is created.",
            )

        val networkAccess =
            ChoiceConfigurationOption.card(
                "networkAccess",
                listOf(
                    DropdownChoice("Mutual TLS", "mtls"),
                    DropdownChoice("WireGuard", "wireguard"),
                ),
                required = true,
                title = "Network access",
                description = "How clients connect to the database over the network.",
            )
    }
}
