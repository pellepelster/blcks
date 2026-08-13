package de.solidblocks.cloud.model.deployments

import de.solidblocks.cloud.model.entities.DeploymentId
import de.solidblocks.cloud.model.entities.DeploymentName
import de.solidblocks.cloud.model.entities.DeploymentResourceId
import de.solidblocks.cloud.model.entities.NamedResourceEntity
import de.solidblocks.cloud.model.entities.ResourceEntityReference
import de.solidblocks.cloud.model.entities.ServerId
import de.solidblocks.cloud.model.entities.ServerResourceId
import de.solidblocks.cloud.model.environments.EnvironmentEntityReference
import de.solidblocks.cloud.model.services.ServiceEntityReference
import de.solidblocks.cloud.model.status.HasEntityStatus
import de.solidblocks.cloud.model.status.HealthEntity
import de.solidblocks.cloud.model.status.StatusEntity
import java.time.Instant

data class DeploymentEntity(
    override val id: DeploymentId,
    override val resourceId: DeploymentResourceId,
    override val name: DeploymentName,
    val service: ServiceEntityReference,
    val servers: List<ResourceEntityReference<ServerId, ServerResourceId>>,
    val version: Int,
    val supersededBy: ResourceEntityReference<DeploymentId, DeploymentResourceId>?,
    val environment: EnvironmentEntityReference,
    val created: Instant,
    val health: HealthEntity,
    val status: StatusEntity<DeploymentStatus>,
) : NamedResourceEntity<DeploymentId, DeploymentResourceId, DeploymentName>,
    HasEntityStatus<DeploymentStatus> {
    override val statusType get() = DeploymentStatus::class
}
