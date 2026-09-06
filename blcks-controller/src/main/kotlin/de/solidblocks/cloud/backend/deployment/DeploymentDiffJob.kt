package de.solidblocks.cloud.backend.deployment

import de.solidblocks.base.entities.DeploymentId
import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.cloud.backend.server.ServerService
import de.solidblocks.cloud.controller.jobs.BaseResourceGroupDiffJob
import de.solidblocks.cloud.controller.providers.ProviderCredentialsService
import de.solidblocks.cloud.controller.provisioner.AnsibleTarget
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.deployments.DeploymentStatus
import de.solidblocks.cloud.model.deployments.DeploymentsRepository
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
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

    /** No provisioning onto a machine the server has not reconciled yet; serverless stays ungated. */
    override fun parentEntity(entity: DeploymentEntity): ParentStatusReference<*>? = entity.server?.asStatusParent()

    override fun credentials(entity: DeploymentEntity) =
        applicationContext.getBean(ProviderCredentialsService::class.java).forDeployment(entity)

    /**
     * The events of this deployment's run authenticate as its target server, so a deployment with
     * no server has nothing to report and gets no target.
     */
    override fun ansibleTarget(entity: DeploymentEntity): AnsibleTarget? {
        val server = entity.server ?: return null
        val token =
            applicationContext.getBean(ServerService::class.java).apiSecret(server.id, adminPermissions())
                ?: throw IllegalStateException("server '${server.name.name}' has no api secret to report ansible events with")

        return AnsibleTarget(entity.resourceId, token)
    }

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
