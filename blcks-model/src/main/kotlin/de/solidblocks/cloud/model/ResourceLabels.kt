package de.solidblocks.cloud.model

import de.solidblocks.cloud.api.resources.ResourceLabelKeys
import de.solidblocks.cloud.api.resources.ResourceLabelKeys.labelValue
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.environments.EnvironmentEntity
import de.solidblocks.cloud.model.references.EnvironmentEntityReference
import de.solidblocks.cloud.model.references.ServiceEntityReference

object ResourceLabels {
    fun environment(entity: EnvironmentEntity) = environment(entity.toReference())

    fun environment(entity: EnvironmentEntityReference) =
        mapOf(
            ResourceLabelKeys.TENANT_NAME to labelValue(entity.tenant.name.name),
            ResourceLabelKeys.TENANT_RESOURCE_ID to labelValue(entity.tenant.resourceId.id),
            ResourceLabelKeys.ENVIRONMENT_NAME to labelValue(entity.name.name),
            ResourceLabelKeys.ENVIRONMENT_RESOURCE_ID to labelValue(entity.resourceId.id),
        )

    fun service(
        environment: EnvironmentEntityReference,
        service: ServiceEntityReference?,
    ) = environment(environment) +
        (
            service?.let {
                mapOf(
                    ResourceLabelKeys.SERVICE_NAME to labelValue(it.name.name),
                    ResourceLabelKeys.SERVICE_RESOURCE_ID to labelValue(it.resourceId.id),
                )
            } ?: emptyMap()
        )

    fun serviceSelector(
        environment: EnvironmentEntityReference,
        service: ServiceEntityReference,
    ) = mapOf(
        ResourceLabelKeys.ENVIRONMENT_RESOURCE_ID to labelValue(environment.resourceId.id),
        ResourceLabelKeys.SERVICE_RESOURCE_ID to labelValue(service.resourceId.id),
    )

    fun deployment(entity: DeploymentEntity) =
        service(entity.environment, entity.service) +
            mapOf(ResourceLabelKeys.DEPLOYMENT_RESOURCE_ID to labelValue(entity.resourceId.id))
}
