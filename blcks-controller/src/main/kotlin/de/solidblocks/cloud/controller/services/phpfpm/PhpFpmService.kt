package de.solidblocks.cloud.controller.services.phpfpm

import de.solidblocks.base.ErrorMessage
import de.solidblocks.cloud.controller.service.ServiceManager
import de.solidblocks.cloud.controller.service.model.ChoiceConfigurationOption
import de.solidblocks.cloud.controller.service.model.ConfigurationOptionContainer
import de.solidblocks.cloud.controller.service.model.ConfigurationOptionContainerType
import de.solidblocks.cloud.controller.service.model.ConfigurationWizardStep
import de.solidblocks.cloud.controller.service.model.DropdownChoice
import de.solidblocks.cloud.controller.service.model.ServiceFrontendConfiguration
import de.solidblocks.cloud.controller.service.model.ServiceFrontendConfigurationCreateWizard
import de.solidblocks.cloud.controller.service.model.ServiceFrontendConfigurationEditor
import de.solidblocks.cloud.controller.service.model.TextConfigurationOption
import de.solidblocks.cloud.controller.service.model.validate
import de.solidblocks.cloud.controller.service.serviceTypeNotAvailable
import de.solidblocks.cloud.model.references.TenantEntityReference
import org.springframework.stereotype.Component

/**
 * PHP applications served by PHP-FPM. The name and the PHP version are chosen on create and are
 * immutable afterwards.
 *
 * Not available for new services yet: every create is refused with
 * `SERVICE_TYPE_NOT_AVAILABLE`, after the version is validated.
 */
@Component
class PhpFpmService : ServiceManager {
    override val type = TYPE

    private val versionChoices = SUPPORTED_VERSIONS.map { DropdownChoice("PHP $it", it) }

    private val createVersionOption =
        ChoiceConfigurationOption.dropdown(
            VERSION,
            choices = versionChoices,
            required = true,
            title = "Version",
            description = "The PHP version.",
        )

    private val versionOption =
        ChoiceConfigurationOption.dropdown(
            VERSION,
            choices = versionChoices,
            title = "Version",
            description = "The PHP version.",
            readonly = true,
        )

    override val frontendConfiguration =
        ServiceFrontendConfiguration(
            type,
            ServiceFrontendConfigurationCreateWizard(
                "PHP",
                listOf(
                    ConfigurationWizardStep(
                        id = RUNTIME_STEP,
                        title = "Runtime",
                        description = "The PHP version of the service",
                        children =
                            listOf(
                                ConfigurationOptionContainer(
                                    id = RUNTIME_STEP,
                                    type = ConfigurationOptionContainerType.vertical,
                                    options = listOf(createVersionOption),
                                ),
                            ),
                    ),
                ),
                description = "PHP applications, served by PHP-FPM",
            ),
            ServiceFrontendConfigurationEditor(
                "PHP",
                listOf(
                    ConfigurationOptionContainer(
                        id = "general",
                        type = ConfigurationOptionContainerType.vertical,
                        title = "General",
                        options =
                            listOf(
                                TextConfigurationOption("name", title = "Name", readonly = true),
                                versionOption,
                            ),
                    ),
                ),
            ),
        )

    override fun defaultConfiguration(configuration: Map<String, Any>): Map<String, Any> =
        if (configuration.containsKey(VERSION)) configuration else configuration + (VERSION to DEFAULT_VERSION)

    override fun validateStep(
        stepId: String,
        attributes: Map<String, Any>,
    ): List<ErrorMessage> =
        if (stepId == RUNTIME_STEP) {
            frontendConfiguration.create.validate(attributes, createVersionOption)
        } else {
            emptyList()
        }

    // the version first, so a malformed request is reported as that
    override fun validateOnCreate(
        tenant: TenantEntityReference,
        name: String,
        configuration: Map<String, Any>,
    ): List<ErrorMessage> =
        frontendConfiguration.create
            .validate(configuration, createVersionOption)
            .ifEmpty { listOf(serviceTypeNotAvailable()) }

    companion object {
        const val TYPE = "php-fpm"

        const val VERSION = "version"

        private const val RUNTIME_STEP = "runtime"

        val SUPPORTED_VERSIONS = listOf("8.3", "8.4", "8.5")

        val DEFAULT_VERSION = SUPPORTED_VERSIONS.last()
    }
}
