package de.solidblocks.cloud.model.deployments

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
    /** The server this deployment targets; null for deployments that run nowhere yet (e.g. pages). */
    val server: ServerEntityReference?,
    /**
     * The service configuration version this deployment rolled out, and with it everything it runs
     * - settings and artifact alike, since the artifact is a value in that version's document.
     * A deployment references nothing else about what it deploys.
     */
    val version: Int,
    val supersededBy: DeploymentEntityReference?,
    val environment: EnvironmentEntityReference,
    val created: Instant,
    /**
     * When a tenant asked for the deployment to be undeployed; null while nobody did. The
     * deployment's own reconcile loop then destroys its resources, and sets [deleted] once every
     * one is gone. Independent of [supersededBy]: a deleted deployment is not superseded, and a
     * superseded one is never deleted - while this is set, no redeploy supersedes the deployment
     * and no takeout of it is made. See ADR 0001.
     */
    val deletionRequested: Instant?,
    /** When the undeploy was complete; null before. A deployment with it set is history. */
    val deleted: Instant?,
    val health: HealthEntity,
    val status: StatusEntity<DeploymentStatus>,
) : ResourceEntity<DeploymentId, DeploymentResourceId>,
    HasEntityStatus<DeploymentStatus> {
    override val statusType get() = DeploymentStatus::class

    /** Not superseded and not deleted: what the service runs in the environment now. */
    val isActive get() = supersededBy == null && deleted == null

    override fun logText() = "deployment of ${service.name}/${environment.name}"
}
