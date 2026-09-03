package de.solidblocks.cloud.model.log

import de.solidblocks.base.entities.DeploymentId
import de.solidblocks.base.entities.DomainId
import de.solidblocks.base.entities.Entity
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.ResourceGroupId
import de.solidblocks.base.entities.ServerId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.TenantId
import de.solidblocks.cloud.model.User
import de.solidblocks.cloud.model.artifacts.ArtifactEntity
import de.solidblocks.cloud.model.connect.ConnectDeviceEntity
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.domains.DomainEntity
import de.solidblocks.cloud.model.environments.EnvironmentEntity
import de.solidblocks.cloud.model.resourcegroups.ResourceGroupEntity
import de.solidblocks.cloud.model.servers.EnvironmentServerEntity
import de.solidblocks.cloud.model.servers.ServerEntity
import de.solidblocks.cloud.model.servers.TenantServerEntity
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.cloud.model.takeouts.TakeoutEntity
import de.solidblocks.cloud.model.tenants.TenantEntity

/** The resource levels an [Entity] attaches to, flattened for the denormalized activity_log row. */
data class ExpandedEntity(
    val tenant: TenantId? = null,
    val resourceGroup: ResourceGroupId? = null,
    val environment: EnvironmentId? = null,
    val service: ServiceId? = null,
    val deployment: DeploymentId? = null,
    val server: ServerId? = null,
    val domain: DomainId? = null,
)

/**
 * Expands an entity to the set of resource ids it belongs to. blcks entities carry their
 * full parents as nested entities, so no repository lookups are needed.
 */
fun Entity<*>.expand(): ExpandedEntity =
    when (this) {
        is TenantEntity -> ExpandedEntity(tenant = id)
        is DomainEntity -> ExpandedEntity(tenant = tenant.id, domain = id)
        is ResourceGroupEntity -> ExpandedEntity(tenant = tenant.id, resourceGroup = id)
        is EnvironmentEntity -> ExpandedEntity(tenant = tenant.id, environment = id)
        is ServiceEntity ->
            ExpandedEntity(
                tenant = resourceGroup.tenant.id,
                resourceGroup = resourceGroup.id,
                service = id,
            )

        // An artifact and a takeout have no column of their own: both are filed under the
        // service they belong to, which is the level a reader looks for them at.
        is ArtifactEntity ->
            ExpandedEntity(
                tenant = service.resourceGroup.tenant.id,
                resourceGroup = service.resourceGroup.id,
                service = service.id,
            )

        is TakeoutEntity ->
            ExpandedEntity(
                tenant = service.resourceGroup.tenant.id,
                resourceGroup = service.resourceGroup.id,
                service = service.id,
                deployment = deployment.id,
            )

        is DeploymentEntity ->
            ExpandedEntity(
                tenant = service.resourceGroup.tenant.id,
                resourceGroup = service.resourceGroup.id,
                environment = environment.id,
                service = service.id,
                deployment = id,
            )

        // A device belongs to a tenant and to nothing smaller, so the tenant is the whole
        // scope; which device it was is in the message, through its logText.
        is ConnectDeviceEntity -> ExpandedEntity(tenant = tenant.id)

        // A user belongs to a tenant and to nothing smaller. The name of a user is PII, so the
        // message names the user by its resource id and not through logText.
        is User -> ExpandedEntity(tenant = tenant)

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
