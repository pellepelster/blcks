package de.solidblocks.cloud.model

import de.solidblocks.cloud.api.resources.ResourceLabelKeys
import de.solidblocks.cloud.api.resources.ResourceLabelKeys.labelValue
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.environments.EnvironmentEntity
import de.solidblocks.cloud.model.references.EnvironmentEntityReference
import de.solidblocks.cloud.model.references.ServiceEntityReference

/**
 * The labels blcks gives a resource at a provider. The only place one is made, the way
 * [ModelConstants] is the only place a name is made.
 *
 * A resource is named from resource ids alone ([ModelConstants.environmentResourceName] and the
 * rest), so the name says nothing to a person who reads it at the provider. The labels carry what
 * the name gave up: each entity above the resource as the name a person reads and as the resource
 * id blcks addresses it by.
 *
 * Which labels a resource carries follows what made it, not which provider it sits at. An AWS tag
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
     * The labels of a resource that belongs to one service in one environment: the machines of a
     * pair and what is made beside them.
     *
     * [service] is null for a machine that fills no slot of a pair - one a tenant made outside a
     * deployment - and the service labels are then left out rather than guessed at.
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
     * The labels of a resource one rollout makes, such as the dns record of a service.
     *
     * Only a resource that a deployment creates carries the deployment: a machine outlives the
     * rollout that placed it (its slot does), so a deployment label on a machine would go stale
     * and report a change on every rollout.
     */
    fun deployment(entity: DeploymentEntity) =
        service(entity.environment, entity.service) +
            mapOf(ResourceLabelKeys.DEPLOYMENT_RESOURCE_ID to labelValue(entity.resourceId.id))
}
