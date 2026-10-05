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

    override fun parentEntity(entity: DeploymentEntity): ParentStatusReference<*>? = entity.server?.asStatusParent()

    override fun credentials(entity: DeploymentEntity) = service.credentials(entity)

    override fun ansibleTarget(entity: DeploymentEntity) = service.ansibleTarget(entity)

    override fun entityId(uuid: UUID) = DeploymentId(uuid)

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
        private val NOT_APPLIED_YET = setOf(DeploymentStatus.pending, DeploymentStatus.waiting)
    }
}
