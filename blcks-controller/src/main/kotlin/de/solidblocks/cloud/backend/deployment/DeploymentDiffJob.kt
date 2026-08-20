package de.solidblocks.cloud.backend.deployment

import de.solidblocks.base.entities.DeploymentId
import de.solidblocks.base.entities.DeploymentName
import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.base.entities.logText
import de.solidblocks.cloud.backend.jobs.BaseResourceGroupDiffJob
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.deployments.DeploymentStatus
import de.solidblocks.cloud.model.deployments.DeploymentsRepository
import de.solidblocks.cloud.model.status.ParentStatusReference
import org.springframework.context.ApplicationContext
import org.springframework.stereotype.Component
import java.util.UUID

/**
 * Reconciles what a deployment provisions, like [de.solidblocks.cloud.backend.server.ServerDiffJob]
 * does for a server.
 *
 * Only the latest deployment of a service/environment pair carries this job:
 * [DeploymentService.create] hands it over from the deployment it supersedes. The [skip] gate is
 * the second half of that - a superseded deployment must never reconcile state the new one owns,
 * and its job may still fire between the supersede and its removal from the scheduler.
 */
@Component
class DeploymentDiffJob(
    applicationContext: ApplicationContext,
    repository: DeploymentsRepository,
    val service: DeploymentService,
) : BaseResourceGroupDiffJob<DeploymentEntity, DeploymentId, DeploymentName, DeploymentResourceId, DeploymentStatus>(
        applicationContext,
        repository,
        DeploymentDiffJob::class,
        DeploymentStatus.ok,
        DeploymentStatus.pending,
        DeploymentStatus.error,
    ) {
    override fun createResourceGroup(entity: DeploymentEntity) = service.createResourceGroup(entity)

    override fun parentEntity(entity: DeploymentEntity): ParentStatusReference<*>? = null

    override fun entityId(uuid: UUID) = DeploymentId(uuid)

    override fun skip(entity: DeploymentEntity) = entity.supersededBy != null

    override fun onDiff(
        entity: DeploymentEntity,
        currentStatus: DeploymentStatus?,
    ) {
        // A deployment owns no resources yet (see DeploymentService.createResourceGroup), so there
        // is no apply job to hand the change to; the pending status the diff records is all that
        // happens until it does.
        logger.info { "diff for ${entity.logText()} has changes, but there is nothing to apply yet" }
    }
}
