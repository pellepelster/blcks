package de.solidblocks.cloud.backend.provisioner

import de.solidblocks.cloud.api.diff.ResourceDiff
import de.solidblocks.cloud.api.diff.logText
import de.solidblocks.cloud.api.resources.ResourceGroup
import de.solidblocks.cloud.api.resources.logText
import de.solidblocks.cloud.backend.health.EntityHealthService
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.stereotype.Component

@Component
class ProvisionerService(
    private val healthService: EntityHealthService,
) {
    private val logger = KotlinLogging.logger {}

    fun apply(
        resourceGroup: ResourceGroup,
        context: ProvisionerContext,
    ): Boolean {
        val diffs = diff(resourceGroup, context) ?: return false
        logger.info { "diff for resource group '${resourceGroup.name}' ${diffs.logText()}" }
        return apply(diffs, resourceGroup, context)
    }

    private fun apply(
        diffs: List<ResourceDiff>,
        resourceGroup: ResourceGroup,
        context: ProvisionerContext,
    ): Boolean = true

    fun diff(
        resourceGroup: ResourceGroup,
        context: ProvisionerContext,
    ): List<ResourceDiff>? {
        logger.info { "creating diff for ${resourceGroup.logText()}" }

        val resources = resourceGroup.hierarchicalResourceList().toSet()
        val result = mutableListOf<ResourceDiff>()

        return result
    }

    /*
    fun <ResourceType : IResource, RuntimeType> list(
        resourceType: Class<ResourceType>,
    ): List<RuntimeType> =
        provisionersFactory.list(resourceType)

     */
}
