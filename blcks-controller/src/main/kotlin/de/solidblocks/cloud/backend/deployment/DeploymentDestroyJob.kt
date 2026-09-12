package de.solidblocks.cloud.backend.deployment

import de.solidblocks.base.entities.DeploymentId
import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.cloud.api.resources.BaseInfrastructureResource
import de.solidblocks.cloud.controller.jobs.BaseResourceGroupDestroyJob
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.deployments.DeploymentStatus
import de.solidblocks.cloud.model.deployments.DeploymentsRepository
import de.solidblocks.cloud.model.status.ParentStatusReference
import org.springframework.context.ApplicationContext
import org.springframework.stereotype.Component
import java.util.UUID

/**
 * Takes down what a deployment provisions once its delete was asked for, and marks the deployment
 * deleted when everything that could go is gone. [DeploymentService.requestDeletion] schedules it
 * in place of the diff and apply jobs, and a restart schedules it again. It recurs until the
 * removal went through and then removes itself.
 */
@Component
class DeploymentDestroyJob(
    applicationContext: ApplicationContext,
    repository: DeploymentsRepository,
    val service: DeploymentService,
) : BaseResourceGroupDestroyJob<DeploymentEntity, DeploymentId, DeploymentResourceId, DeploymentStatus>(
        applicationContext,
        repository,
        DeploymentDestroyJob::class,
        DeploymentStatus.idle,
        DeploymentStatus.working,
        DeploymentStatus.error,
    ) {
    override fun createResourceGroup(entity: DeploymentEntity) = service.createResourceGroup(entity)

    /**
     * The same lock [DeploymentApplyJob] takes - the machine, when there is one. An apply that was
     * queued before the delete was asked for and outlived the stop must not run beside the
     * destroy on one host; under one lock, shedlock runs one and skips the other.
     */
    override fun lockName(entity: DeploymentEntity) = (entity.server?.id ?: entity.id).toString()

    /**
     * Not gated on the server: the records a deployment holds at a provider are removable whatever
     * state its machine is in, and a machine in error must not hold the delete up.
     */
    override fun parentEntity(entity: DeploymentEntity): ParentStatusReference<*>? = null

    override fun credentials(entity: DeploymentEntity) = service.credentials(entity)

    override fun ansibleTarget(entity: DeploymentEntity) = service.ansibleTarget(entity)

    override fun entityId(uuid: UUID) = DeploymentId(uuid)

    /**
     * The service type's say before the deployment is marked deleted, which is what starts the
     * destroy of its machine and volume; see [de.solidblocks.cloud.controller.service.ServiceManager.deletionHold].
     */
    override fun holdAfterDestroy(entity: DeploymentEntity) = service.deletionHold(entity)

    override fun afterDestroy(
        entity: DeploymentEntity,
        skipped: List<BaseInfrastructureResource<*>>,
    ) {
        service.markDeleted(entity, skipped)
    }
}
