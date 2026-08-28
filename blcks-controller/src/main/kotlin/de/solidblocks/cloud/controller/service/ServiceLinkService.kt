package de.solidblocks.cloud.controller.service

import de.solidblocks.base.entities.ServiceId
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.controller.service.model.ServiceLinkConfiguration
import de.solidblocks.cloud.controller.service.model.ServiceLinkVariable
import de.solidblocks.cloud.controller.service.model.ServiceLinkVariableGroup
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.services.ServiceEntity
import org.springframework.context.annotation.Lazy
import org.springframework.stereotype.Service

@Service
class ServiceLinkService(
    @Lazy private val serviceService: ServiceService,
    @Lazy private val serviceManagerRegistry: ServiceManagerRegistry,
    @Lazy private val deploymentService: DeploymentService,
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
