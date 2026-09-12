package de.solidblocks.cloud.controller.service

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.ErrorMessage
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.backend.server.ServerService
import de.solidblocks.cloud.controller.service.model.DeploymentPlacement
import de.solidblocks.cloud.controller.service.model.ServiceLinkConfiguration
import de.solidblocks.cloud.controller.service.model.ServiceLinkVariable
import de.solidblocks.cloud.controller.service.model.ServiceLinkVariableGroup
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.providers.ProviderEntity
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.services.ServiceEntity
import org.springframework.context.annotation.Lazy
import org.springframework.stereotype.Service

@Service
class ServiceLinkService(
    @Lazy private val serviceService: ServiceService,
    @Lazy private val serviceManagerRegistry: ServiceManagerRegistry,
    @Lazy private val deploymentService: DeploymentService,
    @Lazy private val serverService: ServerService,
) {
    data class RenderedGroup(
        val group: ServiceLinkVariableGroup,
        val variables: List<RenderedVariable>,
    )

    data class RenderedVariable(
        val name: String,
        val variable: ServiceLinkVariable,
    )

    fun groups(
        target: ServiceId,
        permissions: ResourcePermissions,
    ): List<RenderedGroup>? {
        val service = serviceService.get(target, permissions) ?: return null
        val configuration = serviceService.getConfiguration(target, permissions) ?: return null
        return groups(service, configuration)
    }

    private fun groups(
        service: ServiceEntity,
        configuration: Map<String, Any>,
    ): List<RenderedGroup> {
        val manager = serviceManagerRegistry.byType(service.type) ?: return emptyList()
        return manager.linkVariableGroups(service, configuration).map { group ->
            RenderedGroup(
                group,
                group.variables.map { RenderedVariable(ModelConstants.linkVariableName(service.name, group.segment, it.name), it) },
            )
        }
    }

    fun variables(
        deployment: DeploymentEntity,
        links: List<ServiceLinkConfiguration>,
        permissions: ResourcePermissions,
    ): Map<String, String> = links.flatMap { link -> variables(deployment, link, permissions).toList() }.toMap()

    private fun variables(
        deployment: DeploymentEntity,
        link: ServiceLinkConfiguration,
        permissions: ResourcePermissions,
    ): Map<String, String> {
        val target =
            serviceService.get(link.target, permissions)
                ?: throw IllegalStateException("${deployment.logText()} links to unknown service ${link.target.uuid}")

        val targetDeployment =
            deploymentService
                .listActive(target.id, permissions)
                .singleOrNull { it.environment.id == deployment.environment.id }
                ?: throw IllegalStateException("${target.logText()} is not deployed in environment '${deployment.environment.name.name}'")

        val targetConfiguration =
            serviceService.getConfiguration(target.id, permissions, targetDeployment.version)
                ?: throw IllegalStateException("${target.logText()} has no configuration version ${targetDeployment.version}")

        val manager =
            serviceManagerRegistry.byType(target.type)
                ?: throw IllegalStateException("${target.logText()} has unknown type '${target.type}'")

        // The variables below carry the address of the target's machine, which routes only inside
        // the network of one provider. [validatePlacement] refuses such a link when a deployment
        // is planned, but it can only compare the machines the two sides hold at that moment: a
        // side that held none is let through, and either side can be made again on another
        // provider afterwards. Thus the rule is held again here, where the address is handed
        // over, and a link across providers fails the rollout instead of giving the service a
        // host it cannot open.
        val provider = providerOf(deployment, permissions)
        val targetProvider = providerOf(targetDeployment, permissions)
        if (provider != null && targetProvider != null && provider.id != targetProvider.id) {
            throw IllegalStateException(
                "${deployment.logText()} runs at ${provider.logText()} and links to ${target.logText()}, which runs " +
                    "at ${targetProvider.logText()}; two services can only link when they run at the same provider",
            )
        }

        val offered = groups(target, targetConfiguration).associateBy { it.group.id }
        val values = manager.linkVariableValues(targetDeployment, targetConfiguration)

        return link.groups
            .flatMap { id ->
                val group =
                    offered[id]
                        ?: throw IllegalStateException("${target.logText()} no longer offers link variable group '$id'")
                val groupValues =
                    values[id]
                        ?: throw IllegalStateException("${target.logText()} resolved no values for link variable group '$id'")

                group.variables.map { rendered ->
                    val value =
                        groupValues[rendered.variable.name]
                            ?: throw IllegalStateException("${target.logText()} resolved no value for '${rendered.name}'")
                    rendered.name to value
                }
            }.toMap()
    }

    /**
     * The links of [service] that a deployment at [placement] could not resolve.
     *
     * A link publishes the address of the target's server (see `linkVariableValues`) - its private
     * address where the provider has a network of ours - which routes only from a server in the
     * same environment at the same provider. A link across either boundary gives the linking
     * service a host it cannot open.
     *
     * Neither condition is a property of a service, and a service reaches an environment only
     * through a deployment, so this is answered when a deployment says where it goes. Every link is
     * read, so one refusal names each wrong link.
     *
     * [attribute] is the configuration attribute the links come from, which the errors name.
     */
    fun validatePlacement(
        service: ServiceEntity,
        links: List<ServiceLinkConfiguration>,
        placement: DeploymentPlacement,
        attribute: String,
        permissions: ResourcePermissions,
    ): List<ErrorMessage> =
        links.mapNotNull { link ->
            // A link to a service that is gone is refused when the link is saved, not here.
            val target = serviceService.get(link.target, permissions) ?: return@mapNotNull null

            val targetDeployment =
                deploymentService
                    .listActive(target.id, permissions)
                    .singleOrNull { it.environment.id == placement.environment.id }
                    // The same question [variables] asks at rollout, so the two cannot disagree. The
                    // pair outlives an undeploy, so the pair alone would answer for a service that
                    // no longer runs there.
                    ?: return@mapNotNull ErrorMessage(
                        ErrorCodes.LINK_NOT_IN_ENVIRONMENT,
                        attribute,
                        "${service.logText()} links to ${target.logText()}, which does not run in " +
                            "${placement.environment.logText()}; deploy the linked service in that environment first",
                    )

            // The rule compares two machines. A side that runs on none has no provider, and it
            // publishes no machine address either, so there is nothing that cannot be reached.
            val provider = placement.provider ?: return@mapNotNull null
            val targetProvider = providerOf(targetDeployment, permissions) ?: return@mapNotNull null

            if (targetProvider.id == provider.id) {
                null
            } else {
                ErrorMessage(
                    ErrorCodes.LINK_PROVIDER_MISMATCH,
                    attribute,
                    "${service.logText()} runs at ${provider.logText()} and links to ${target.logText()}, which " +
                        "runs at ${targetProvider.logText()}; two services can only link when they run at the " +
                        "same provider",
                )
            }
        }

    /** The provider of the machine [deployment] reached, or null when it reached none. */
    private fun providerOf(
        deployment: DeploymentEntity,
        permissions: ResourcePermissions,
    ): ProviderEntity? = deployment.server?.let { serverService.get(it.id, permissions)?.serverType?.provider }
}
