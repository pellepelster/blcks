package de.solidblocks.cloud.model.deployments

import de.solidblocks.cloud.model.entities.DeploymentId
import de.solidblocks.cloud.model.entities.DeploymentResourceId
import de.solidblocks.cloud.model.entities.ResourceEntity
import de.solidblocks.cloud.model.entities.ResourceEntityBreadcrumb
import de.solidblocks.cloud.model.environments.EnvironmentEntityBreadcrumb
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.cloud.model.status.EntityStatus
import de.solidblocks.cloud.model.status.HealthEntity
import java.time.Instant

data class DeploymentEntity(
    override val id: DeploymentId,
    override val resourceId: DeploymentResourceId,
    val service: ServiceEntity,
    val supersededBy: ResourceEntityBreadcrumb<DeploymentId, DeploymentResourceId>?,
    val environment: EnvironmentEntityBreadcrumb,
    val created: Instant,
    val serviceConfigurationVersion: Int,
    val health: HealthEntity,
    val status: EntityStatus?,
    val version: Int,
) : ResourceEntity<DeploymentId, DeploymentResourceId>
