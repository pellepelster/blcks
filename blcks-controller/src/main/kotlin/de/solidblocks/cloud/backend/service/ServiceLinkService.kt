package de.solidblocks.cloud.backend.service

import de.solidblocks.base.entities.ServiceId
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.backend.service.model.ServiceLinkConfiguration
import de.solidblocks.cloud.backend.service.model.ServiceLinkConfigurationOption.Companion.GROUPS
import de.solidblocks.cloud.backend.service.model.ServiceLinkConfigurationOption.Companion.SERVICE
import de.solidblocks.cloud.backend.service.model.ServiceLinkVariable
import de.solidblocks.cloud.backend.service.model.ServiceLinkVariableGroup
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.services.ServiceEntity
import org.springframework.context.annotation.Lazy
import org.springframework.stereotype.Service
import java.util.UUID

/**
 * What a link is made of, in one place: how a configuration document states one, which groups a
 * target offers, and what those groups are worth for a deployment. A manager that links states
 * its option and asks here; a manager that is linked to declares its groups and their values and
 * never sees a variable name - the name is rendered here, through `ModelConstants`, so the dialog
 * and the machine agree on it.
 */
@Service
class ServiceLinkService(
    // lazy: the registry collects the managers, and the managers that link hold this service
    @Lazy private val serviceService: ServiceService,
    @Lazy private val serviceManagerRegistry: ServiceManagerRegistry,
    @Lazy private val deploymentService: DeploymentService,
) {
    /** A group with its variable names rendered for [target], which is what the dialog shows. */
    data class RenderedGroup(
        val group: ServiceLinkVariableGroup,
        val variables: List<RenderedVariable>,
    )

    data class RenderedVariable(
        val name: String,
        val variable: ServiceLinkVariable,
    )

    /** The links [configuration] holds under [attribute]; an entry that names no service is skipped. */
    fun links(
        configuration: Map<String, Any?>,
        attribute: String,
    ): List<ServiceLinkConfiguration> =
        (configuration[attribute] as? List<*>).orEmpty().mapNotNull { entry ->
            val item = entry as? Map<*, *> ?: return@mapNotNull null
            val target =
                (item[SERVICE] as? String)
                    ?.let { runCatching { UUID.fromString(it) }.getOrNull() }
                    ?: return@mapNotNull null
            val groups = (item[GROUPS] as? List<*>).orEmpty().mapNotNull { it as? String }.toSet()
            ServiceLinkConfiguration(ServiceId(target), groups)
        }

    fun referencedServices(
        configuration: Map<String, Any?>,
        attribute: String,
    ): List<ServiceId> = links(configuration, attribute).map { it.target }

    /**
     * The groups a link to [target] can export, as of its newest configuration, with every variable
     * name rendered. Null when [permissions] cannot see the service.
     */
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

    /**
     * The environment [deployment] hands its application for the links its pinned [configuration]
     * holds: for each link the target's active deployment in the same environment, that
     * deployment's own pinned configuration, and the values its manager resolves for the ticked
     * groups - named the way [groups] named them in the dialog.
     *
     * A link whose target is not deployed beside the source, or whose ticked group the target no
     * longer offers, fails the apply by throwing: the application was configured to have those
     * variables, and starting it without them is the failure that is hardest to see.
     */
    fun variables(
        deployment: DeploymentEntity,
        configuration: Map<String, Any?>,
        attribute: String,
        permissions: ResourcePermissions,
    ): Map<String, String> =
        links(configuration, attribute)
            .flatMap { link -> variables(deployment, link, permissions).toList() }
            .toMap()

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
}
