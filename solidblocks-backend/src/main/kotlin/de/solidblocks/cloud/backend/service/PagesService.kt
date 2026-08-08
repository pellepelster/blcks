package de.solidblocks.cloud.backend.service

import de.solidblocks.cloud.backend.caddy.CaddyProxyManager
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.backend.service.model.ConfigurationOptionContainer
import de.solidblocks.cloud.backend.service.model.ConfigurationOptionContainerType
import de.solidblocks.cloud.backend.service.model.ServiceFrontendConfiguration
import de.solidblocks.cloud.backend.service.model.ServiceFrontendConfigurationCreateWizard
import de.solidblocks.cloud.backend.service.model.ServiceFrontendConfigurationEditor
import de.solidblocks.cloud.backend.service.model.TextConfigurationOption
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.services.ServiceEntity
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.context.annotation.Lazy
import org.springframework.stereotype.Component

@Component
class PagesService(
    // lazy: both reach back into the service layer, which collects all managers
    @Lazy private val deploymentService: DeploymentService,
    @Lazy private val caddyProxyManager: CaddyProxyManager,
    private val environmentService: EnvironmentService,
) : ServiceManager {
    private val logger = KotlinLogging.logger {}

    override val type = TYPE

    override fun frontendConfiguration() =
        ServiceFrontendConfiguration(
            type,
            // no extra steps: the registry's standard "General" step (required name)
            // is the whole create dialog
            ServiceFrontendConfigurationCreateWizard("Pages", emptyList()),
            ServiceFrontendConfigurationEditor(
                "Pages",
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

    override fun afterCreate(
        service: ServiceEntity,
        configuration: Map<String, Any>,
        permissions: ResourcePermissions,
    ) {
        deploy(service, permissions)
        caddyProxyManager.reconcile()
    }

    override fun afterUpdate(
        service: ServiceEntity,
        configuration: Map<String, Any>,
        permissions: ResourcePermissions,
    ) {
        deploy(service, permissions)
        caddyProxyManager.reconcile()
    }

    /**
     * Every created or updated page is rolled out right away: a deployment of the
     * latest configuration into the tenant's default environment. Skipped (with a
     * warning) when the tenant has no default environment yet.
     */
    private fun deploy(
        service: ServiceEntity,
        permissions: ResourcePermissions,
    ) {
        val environment = environmentService.getDefault(service.resourceGroup.tenant.id, permissions)
        if (environment == null) {
            logger.warn {
                "not deploying page '${service.name.name}': tenant has no default environment"
            }
            return
        }

        deploymentService.create(service.id, environment.id, null, permissions)
    }

    companion object {
        const val TYPE = "pages"

        /** The S3 bucket a page service's files are uploaded to. */
        fun bucket(
            tenantName: String,
            pageName: String,
        ) = "$tenantName-$pageName"
    }
}
