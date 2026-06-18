package de.solidblocks.backend.service

import de.solidblocks.backend.error.ErrorMessage
import de.solidblocks.backend.service.model.ChoiceConfigurationOption
import de.solidblocks.backend.service.model.ConfigurationOptionContainer
import de.solidblocks.backend.service.model.ConfigurationOptionContainerType
import de.solidblocks.backend.service.model.ConfigurationOptionTabContainer
import de.solidblocks.backend.service.model.ConfigurationWizardStep
import de.solidblocks.backend.service.model.DropdownChoice
import de.solidblocks.backend.service.model.LinkVariable
import de.solidblocks.backend.service.model.ServiceFrontendConfiguration
import de.solidblocks.backend.service.model.ServiceFrontendConfigurationCreateWizard
import de.solidblocks.backend.service.model.ServiceFrontendConfigurationEditor
import de.solidblocks.backend.service.model.valueOf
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
                        id = "extensions",
                        description =
                            "Optionally preload extension libraries when the server starts. " +
                                "You can change these later from the service editor.",
                        children =
                            listOf(
                                ConfigurationOptionContainer(
                                    id = "extensions",
                                    type = ConfigurationOptionContainerType.vertical,
                                    title = "Shared libraries",
                                    description =
                                        "Loaded via shared_preload_libraries; changing the " +
                                            "selection restarts the database.",
                                    options = listOf(preloadLibraries),
                                ),
                            ),
                    ),
                ),
            ),
            ServiceFrontendConfigurationEditor(
                "PostgreSQL",
                listOf(
                    ConfigurationOptionTabContainer(
                        id = "version",
                        description = "The PostgreSQL major version this instance runs.",
                        children = listOf(general),
                    ),
                ),
            ),
        )

    override fun validateOnCreate(
        name: String,
        configuration: Map<String, Any>,
    ): List<ErrorMessage> =
        buildList {
            // `version` is a dropdown choice, so `valueOf` is typed as `String?` — no casting at the call site.
            val selected = frontendConfiguration().create.valueOf(configuration, version)
            if (selected != null && selected !in version.choices.map { it.name }) {
                add(ErrorMessage("INVALID_VERSION", version.attribute, "unknown PostgreSQL version '$selected'"))
            }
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

        val preloadLibraries =
            ChoiceConfigurationOption.tag(
                "preloadLibraries",
                listOf(
                    DropdownChoice("pg_stat_statements", "pg_stat_statements"),
                    DropdownChoice("pgaudit", "pgaudit"),
                    DropdownChoice("auto_explain", "auto_explain"),
                ),
                title = "Preloaded libraries",
                description = "Added to shared_preload_libraries at startup.",
            )
    }
}
