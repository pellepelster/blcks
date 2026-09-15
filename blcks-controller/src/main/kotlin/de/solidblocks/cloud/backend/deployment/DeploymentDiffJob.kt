package de.solidblocks.cloud.backend.deployment

import de.solidblocks.base.entities.DeploymentId
import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.cloud.controller.jobs.BaseResourceGroupDiffJob
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.deployments.DeploymentStatus
import de.solidblocks.cloud.model.deployments.DeploymentsRepository
import de.solidblocks.cloud.model.status.ParentStatusReference
import de.solidblocks.cloud.model.status.asStatusParent
import org.springframework.context.ApplicationContext
import org.springframework.stereotype.Component
import java.util.UUID

/**
 * Reconciles what a deployment provisions, as
 * [de.solidblocks.cloud.backend.server.ServerDiffJob] does for a server.
 *
 * Only the latest deployment of a pair carries this job; [DeploymentService.create] hands it over
 * from the deployment it supersedes. The [skip] gate is the second half: a superseded deployment
 * must never reconcile state the new one owns, and its job may still fire before it is removed.
 */
@Component
class DeploymentDiffJob(
    applicationContext: ApplicationContext,
    repository: DeploymentsRepository,
    val service: DeploymentService,
) : BaseResourceGroupDiffJob<DeploymentEntity, DeploymentId, DeploymentResourceId, DeploymentStatus>(
        applicationContext,
        repository,
        DeploymentDiffJob::class,
        DeploymentStatus.idle,
        DeploymentStatus.pending,
        DeploymentStatus.working,
        DeploymentStatus.error,
        DeploymentStatus.waiting,
    ) {
    override fun createResourceGroup(entity: DeploymentEntity) = service.createResourceGroup(entity)

    /** No provisioning onto a machine the server has not reconciled yet; serverless stays ungated. */
    override fun parentEntity(entity: DeploymentEntity): ParentStatusReference<*>? = entity.server?.asStatusParent()

    override fun credentials(entity: DeploymentEntity) = service.credentials(entity)

    override fun ansibleTarget(entity: DeploymentEntity) = service.ansibleTarget(entity)

    override fun entityId(uuid: UUID) = DeploymentId(uuid)

    /**
     * Applies only what was not applied before: a deployment with no status yet, one still pending
     * its first successful apply, or one this run took out of the wait for its server. Anything
     * further along is left to the next status change. A `working` deployment never gets here,
     * because the base class does not diff one.
     */
    override fun onDiff(
        entity: DeploymentEntity,
        currentStatus: DeploymentStatus?,
    ) {
        if (currentStatus != null && currentStatus !in NOT_APPLIED_YET) {
            logger.info { "not applying ${entity.logText()}, it is '$currentStatus'" }
            return
        }

        jobManager.scheduleOneShot(entity, DeploymentApplyJob::class.java)
    }

    companion object {
        /**
         * The statuses a deployment can be applied from. `waiting` is one of them: the server was
         * not ready when the gate last fired, so this diff is the first run of the rollout, and
         * leaving it out would cost the deployment one more diff interval for nothing.
         */
        private val NOT_APPLIED_YET = setOf(DeploymentStatus.pending, DeploymentStatus.waiting)
    }
}
