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
    /**
     * The servers this deployment reached, one instance each. Empty for a type on shared
     * infrastructure, and for a pair with no placement yet.
     *
     * Written from the placement slots when the deployment is created and never moved, so a
     * superseded deployment keeps the record of where it ran.
     */
    val instances: List<DeploymentInstanceEntity>,
    /**
     * The service configuration version this deployment runs, settings and artifact alike, because
     * the artifact is a value in that version's document. A deployment references nothing else.
     */
    val version: Int,
    val supersededBy: DeploymentEntityReference?,
    val environment: EnvironmentEntityReference,
    val created: Instant,
    /**
     * When a tenant asked for the deployment to be undeployed; null while nobody did. The reconcile
     * loop then destroys its resources and sets [deleted]. Independent of [supersededBy]: while
     * this is set, no redeploy supersedes the deployment and no takeout is made.
     */
    override val deletionRequested: Instant?,
    /** When the undeploy was complete; null before. A deployment with it set is history. */
    override val deleted: Instant?,
    val health: HealthEntity,
    val status: StatusEntity<DeploymentStatus>,
) : ResourceEntity<DeploymentId, DeploymentResourceId>,
    DeletableEntity,
    HasEntityStatus<DeploymentStatus> {
    override val statusType get() = DeploymentStatus::class

    /**
     * The one server this deployment reached, or null when it reached none.
     *
     * A deployment reaches one server today, so this reads the only instance. It goes when a
     * service can be deployed to several: a caller then names the instance it means.
     */
    val server: ServerEntityReference? get() = instances.firstOrNull()?.server

    /**
     * Not superseded and not deleted: what the service runs in the environment now. Narrower than
     * [DeletableEntity.isActive], because a deployment also stops being current when a newer one
     * takes its place.
     */
    override val isActive get() = supersededBy == null && deleted == null

    /**
     * A deployment has no name, so it is named by the pair that holds it, in the same shape as
     * [de.solidblocks.cloud.model.serviceenvironments.ServiceEnvironmentEntity] names that pair.
     */
    override fun logText() = "deployment of service '${service.name.name}' in environment '${environment.name.name}'"
}
