package de.solidblocks.cloud.model.deployments

import de.solidblocks.base.entities.DeploymentId
import de.solidblocks.base.entities.DeploymentName
import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.base.entities.NamedResourceEntity
import de.solidblocks.base.entities.ResourceEntityReference
import de.solidblocks.cloud.model.environments.EnvironmentEntityReference
import de.solidblocks.cloud.model.servers.ServerEntityReference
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
    /** The server this deployment targets; null for deployments that run nowhere yet (e.g. pages). */
    val server: ServerEntityReference?,
    /**
     * The service configuration version this deployment rolled out, and with it everything it runs
     * - settings and artifact alike, since the artifact is a value in that version's document.
     * A deployment references nothing else about what it deploys.
     */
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
