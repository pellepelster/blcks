package de.solidblocks.cloud.backend.deployment

import de.solidblocks.base.entities.DeploymentId
import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.cloud.controller.jobs.BaseResourceGroupApplyJob
import de.solidblocks.cloud.controller.service.ServiceManagerRegistry
import de.solidblocks.cloud.controller.service.ServiceService
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.deployments.DeploymentStatus
import de.solidblocks.cloud.model.deployments.DeploymentsRepository
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.status.ParentStatusReference
import de.solidblocks.cloud.model.status.asStatusParent
import org.springframework.context.ApplicationContext
import org.springframework.stereotype.Component
import java.util.UUID

@Component
class DeploymentApplyJob(
    applicationContext: ApplicationContext,
    repository: DeploymentsRepository,
    val service: DeploymentService,
) : BaseResourceGroupApplyJob<DeploymentEntity, DeploymentId, DeploymentResourceId, DeploymentStatus>(
        applicationContext,
        repository,
        DeploymentApplyJob::class,
        DeploymentStatus.idle,
        DeploymentStatus.working,
        DeploymentStatus.error,
    ) {
    override fun createResourceGroup(entity: DeploymentEntity) = service.createResourceGroup(entity)

    override fun lockName(entity: DeploymentEntity) = (entity.server?.id ?: entity.id).toString()

    override fun parentEntity(entity: DeploymentEntity): ParentStatusReference<*>? = entity.server?.asStatusParent()

    override fun credentials(entity: DeploymentEntity) = service.credentials(entity)

    override fun ansibleTarget(entity: DeploymentEntity) = service.ansibleTarget(entity)

    override fun entityId(uuid: UUID) = DeploymentId(uuid)

    override fun afterApply(entity: DeploymentEntity) {
        val serviceManagerRegistry = applicationContext.getBean(ServiceManagerRegistry::class.java)
        val serviceManager =
            serviceManagerRegistry.byType(entity.service.type) ?: throw RuntimeException("service type ${entity.service.type} not found")

        val serviceService = applicationContext.getBean(ServiceService::class.java)
        val service =
            serviceService.get(entity.service.id, adminPermissions())
                ?: throw RuntimeException("deployment ${entity.id.uuid} references unknown service ${entity.service.id.uuid}")
        val configuration =
            serviceService.getConfiguration(entity.service.id, adminPermissions(), entity.version).orEmpty()

        serviceManager.afterDeploy(service, configuration, adminPermissions())
    }
}
