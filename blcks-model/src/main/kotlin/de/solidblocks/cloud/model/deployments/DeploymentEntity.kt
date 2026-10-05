package de.solidblocks.cloud.model.deployments

import de.solidblocks.base.entities.DeletableEntity
import de.solidblocks.base.entities.DeploymentId
import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.base.entities.ResourceEntity
import de.solidblocks.cloud.model.references.DeploymentEntityReference
import de.solidblocks.cloud.model.references.EnvironmentEntityReference
import de.solidblocks.cloud.model.references.ServerEntityReference
import de.solidblocks.cloud.model.references.ServiceEntityReference
import de.solidblocks.cloud.model.status.HasEntityStatus
import de.solidblocks.cloud.model.status.HealthEntity
import de.solidblocks.cloud.model.status.StatusEntity
import java.time.Instant

data class DeploymentEntity(
    override val id: DeploymentId,
    override val resourceId: DeploymentResourceId,
    val service: ServiceEntityReference,
    val instances: List<DeploymentInstanceEntity>,
    val version: Int,
    val supersededBy: DeploymentEntityReference?,
    val environment: EnvironmentEntityReference,
    val created: Instant,
    override val deletionRequested: Instant?,
    override val deleted: Instant?,
    val health: HealthEntity,
    val status: StatusEntity<DeploymentStatus>,
) : ResourceEntity<DeploymentId, DeploymentResourceId>,
    DeletableEntity,
    HasEntityStatus<DeploymentStatus> {
    override val statusType get() = DeploymentStatus::class

    val server: ServerEntityReference? get() = instances.firstOrNull()?.server

    override val isActive get() = supersededBy == null && deleted == null

    override fun logText() = "deployment of service '${service.name.name}' in environment '${environment.name.name}'"
}
