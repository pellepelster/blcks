package de.solidblocks.model.deployments

import de.solidblocks.model.entities.DeploymentId
import de.solidblocks.model.entities.DeploymentResourceId
import de.solidblocks.model.entities.ResourceEntity
import de.solidblocks.model.entities.ResourceEntityBreadcrumb
import de.solidblocks.model.environments.EnvironmentEntityBreadcrumb
import de.solidblocks.model.services.ServiceEntity
import de.solidblocks.model.status.EntityStatus
import de.solidblocks.model.status.HealthEntity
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
