package de.solidblocks.cloud.model.log

import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.domains.DomainEntity
import de.solidblocks.cloud.model.entities.DeploymentId
import de.solidblocks.cloud.model.entities.Entity
import de.solidblocks.cloud.model.entities.EnvironmentId
import de.solidblocks.cloud.model.entities.ResourceGroupId
import de.solidblocks.cloud.model.entities.ServerId
import de.solidblocks.cloud.model.entities.ServiceId
import de.solidblocks.cloud.model.entities.TenantId
import de.solidblocks.cloud.model.environments.EnvironmentEntity
import de.solidblocks.cloud.model.resourcegroups.ResourceGroupEntity
import de.solidblocks.cloud.model.servers.EnvironmentServerEntity
import de.solidblocks.cloud.model.servers.ServerEntity
import de.solidblocks.cloud.model.servers.TenantServerEntity
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.cloud.model.tenants.TenantEntity

/** The resource levels an [Entity] attaches to, flattened for the denormalized activity_log row. */
data class ExpandedEntity(
    val tenant: TenantId? = null,
    val resourceGroup: ResourceGroupId? = null,
    val environment: EnvironmentId? = null,
    val service: ServiceId? = null,
    val deployment: DeploymentId? = null,
    val server: ServerId? = null,
)

/**
 * Expands an entity to the set of resource ids it belongs to. blcks entities carry their
 * full parents as nested entities, so no repository lookups are needed.
 */
fun Entity<*>.expand(): ExpandedEntity =
    when (this) {
        is TenantEntity -> ExpandedEntity(tenant = id)
        // activity_log has no domain column, so a domain's entries hang off its tenant.
        // They are still findable by the domain's own id only through the tenant's log.
        is DomainEntity -> ExpandedEntity(tenant = tenant)
        is ResourceGroupEntity -> ExpandedEntity(tenant = tenant.id, resourceGroup = id)
        is EnvironmentEntity -> ExpandedEntity(tenant = tenant.id, environment = id)
        is ServiceEntity ->
            ExpandedEntity(
                tenant = resourceGroup.tenant.id,
                resourceGroup = resourceGroup.id,
                service = id,
            )

        is DeploymentEntity ->
            ExpandedEntity(
                tenant = service.resourceGroup.tenant.id,
                resourceGroup = service.resourceGroup.id,
                environment = environment.id,
                service = service.id,
                deployment = id,
            )

        is ServerEntity -> ExpandedEntity(server = id)
        is TenantServerEntity -> ExpandedEntity(tenant = tenant.id, server = id)
        is EnvironmentServerEntity ->
            ExpandedEntity(
                tenant = environment.tenant.id,
                environment = environment.id,
                server = id,
            )

        else -> throw IllegalArgumentException("unsupported entity '${this.javaClass.name}'")
    }
