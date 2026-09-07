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
 * deleted when everything that could go is gone. Scheduled by [DeploymentService.requestDeletion]
 * in place of the diff and apply jobs, and again after a restart for a deployment still mid-way;
 * it recurs until the removal went through, and retires itself once the row says it did.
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

    /** Done once the row says so; a run that fires after that has nothing left to do. */
    override fun isRetired(entity: DeploymentEntity) = entity.deleted != null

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

    override fun afterDestroy(
        entity: DeploymentEntity,
        skipped: List<BaseInfrastructureResource<*>>,
    ) {
        service.markDeleted(entity, skipped)
    }
}
