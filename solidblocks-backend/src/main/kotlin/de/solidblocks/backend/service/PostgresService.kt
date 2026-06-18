package de.solidblocks.backend.service

import de.solidblocks.backend.service.model.ChoiceConfigurationOption
import de.solidblocks.backend.service.model.ChoiceDisplay
import de.solidblocks.backend.service.model.ConfigurationOptionContainer
import de.solidblocks.backend.service.model.ConfigurationOptionContainerType
import de.solidblocks.backend.service.model.ConfigurationOptionTabContainer
import de.solidblocks.backend.service.model.ConfigurationWizardStep
import de.solidblocks.backend.service.model.DropdownChoice
import de.solidblocks.backend.service.model.LinkVariable
import de.solidblocks.backend.service.model.ServiceFrontendConfiguration
import de.solidblocks.backend.service.model.ServiceFrontendConfigurationCreateWizard
import de.solidblocks.backend.service.model.ServiceFrontendConfigurationEditor
import org.springframework.stereotype.Component

@Component
class PostgresService : ServiceManager {
    override val type = "postgresql"

    val postgresVersion =
        ChoiceConfigurationOption(
            "version",
            listOf(
                DropdownChoice("PostgreSQL 16", "16"),
                DropdownChoice("PostgreSQL 15", "15"),
                DropdownChoice("PostgreSQL 14", "14"),
            ),
            required = true,
        )

    val general =
        ConfigurationOptionContainer(
            id = "general",
            type = ConfigurationOptionContainerType.vertical,
            options =
                listOf(postgresVersion),
        )

    override fun frontendConfiguration(): ServiceFrontendConfiguration =
        ServiceFrontendConfiguration(
            type,
            ServiceFrontendConfigurationCreateWizard(
                "PostgreSQL",
                listOf(
                    ConfigurationWizardStep(
                        id = "step1",
                        children = listOf(general),
                    ),
                    ConfigurationWizardStep(
                        id = "step2",
                        children =
                            listOf(
                                ConfigurationOptionContainer(
                                    id = "extensions",
                                    type = ConfigurationOptionContainerType.vertical,
                                    options =
                                        listOf(
                                            ChoiceConfigurationOption(
                                                "preloadLibraries",
                                                listOf(
                                                    DropdownChoice(
                                                        "pg_stat_statements",
                                                        "pg_stat_statements",
                                                    ),
                                                    DropdownChoice("pgaudit", "pgaudit"),
                                                    DropdownChoice("auto_explain", "auto_explain"),
                                                ),
                                                ChoiceDisplay.tag,
                                            ),
                                        ),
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
                        children = listOf(general),
                    ),
                ),
            ),
        )

    override fun linkVariables(consumerType: String): List<LinkVariable> =
        listOf(
            LinkVariable("host", "Database host"),
            LinkVariable("port", "Database port"),
            LinkVariable("database", "Database name"),
            LinkVariable("username", "Database user"),
            LinkVariable("password", "Database password"),
        )
}
