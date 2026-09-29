package de.solidblocks.cloud.model

import de.solidblocks.cloud.api.resources.ResourceLabelKeys
import de.solidblocks.cloud.api.resources.ResourceLabelKeys.labelValue
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.environments.EnvironmentEntity
import de.solidblocks.cloud.model.references.EnvironmentEntityReference
import de.solidblocks.cloud.model.references.ServiceEntityReference

/**
 * The labels blcks gives a resource at a provider. The only place one is made, as [ModelConstants]
 * is the only place a name is made.
 *
 * A resource is named from resource ids alone, so the name says nothing at the provider. The labels
 * carry what the name gave up: each entity above the resource, as a readable name and as a
 * resource id.
 *
 * Which labels a resource carries follows what made it, not which provider it sits at: an AWS tag
 * and a hetzner label take the same map.
 */
object ResourceLabels {
    /** The labels of a resource an environment owns: its bucket, its IAM user, its network. */
    fun environment(entity: EnvironmentEntity) = environment(entity.toReference())

    /** The same from a reference, which is all a deployment carries of its environment. */
    fun environment(entity: EnvironmentEntityReference) =
        mapOf(
            ResourceLabelKeys.TENANT_NAME to labelValue(entity.tenant.name.name),
            ResourceLabelKeys.TENANT_RESOURCE_ID to labelValue(entity.tenant.resourceId.id),
            ResourceLabelKeys.ENVIRONMENT_NAME to labelValue(entity.name.name),
            ResourceLabelKeys.ENVIRONMENT_RESOURCE_ID to labelValue(entity.resourceId.id),
        )

    /**
     * The labels of a resource belonging to one service in one environment: the servers of a pair
     * and what is made beside them. [service] is null for a server that fills no slot, and the
     * service labels are then left out.
     */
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

    /**
     * The labels that pick the servers of one service in one environment, for a resource that
     * attaches by label selector, such as a firewall. Resource ids only: a name can be cut to fit a
     * label value, and a selector must not match the servers of a second service.
     */
    fun serviceSelector(
        environment: EnvironmentEntityReference,
        service: ServiceEntityReference,
    ) = mapOf(
        ResourceLabelKeys.ENVIRONMENT_RESOURCE_ID to labelValue(environment.resourceId.id),
        ResourceLabelKeys.SERVICE_RESOURCE_ID to labelValue(service.resourceId.id),
    )

    /**
     * The labels of a resource one deployment makes, such as the dns record of a service. Only such
     * a resource carries the deployment: a server outlives the deployment that placed it, so a
     * deployment label on it would report a change on every redeploy.
     */
    fun deployment(entity: DeploymentEntity) =
        service(entity.environment, entity.service) +
            mapOf(ResourceLabelKeys.DEPLOYMENT_RESOURCE_ID to labelValue(entity.resourceId.id))
}
