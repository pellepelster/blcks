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
) : BaseResourceGroupDiffJob<DeploymentEntity, DeploymentId, DeploymentResourceId, DeploymentStatus>(
        applicationContext,
        repository,
        DeploymentDiffJob::class,
        DeploymentStatus.idle,
        DeploymentStatus.pending,
        DeploymentStatus.working,
        DeploymentStatus.error,
    ) {
    override fun createResourceGroup(entity: DeploymentEntity) = service.createResourceGroup(entity)

    /**
     * A deployment whose delete was asked for is [DeploymentDestroyJob]'s from then on: a diff of
     * it would find everything the destroy removed missing and schedule an apply to put it back.
     * [DeploymentService.requestDeletion] stops this job; this is the backstop for a stop that
     * missed it.
     */
    override fun isRetired(entity: DeploymentEntity) = entity.deletionRequested != null

    /** No provisioning onto a machine the server has not reconciled yet; serverless stays ungated. */
    override fun parentEntity(entity: DeploymentEntity): ParentStatusReference<*>? = entity.server?.asStatusParent()

    override fun credentials(entity: DeploymentEntity) = service.credentials(entity)

    override fun ansibleTarget(entity: DeploymentEntity) = service.ansibleTarget(entity)

    override fun entityId(uuid: UUID) = DeploymentId(uuid)

    /**
     * Applies only what has not been applied before: a deployment that never reached a status, or
     * one still pending its first successful apply. Anything further along - idle or error - is
     * left to the next status change rather than reapplied under it. A deployment that is `working`
     * never gets here: the base class does not diff one, which is what keeps this diff off a
     * deployment its own apply is halfway through.
     */
    override fun onDiff(
        entity: DeploymentEntity,
        currentStatus: DeploymentStatus?,
    ) {
        if (currentStatus != null && currentStatus != DeploymentStatus.pending) {
            logger.info { "not applying ${entity.logText()}, it is '$currentStatus'" }
            return
        }

        jobManager.scheduleOneShot(entity, DeploymentApplyJob::class.java)
    }
}
