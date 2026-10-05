package de.solidblocks.cloud.backend.environment

import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.EnvironmentResourceId
import de.solidblocks.cloud.api.resources.BaseInfrastructureResource
import de.solidblocks.cloud.controller.jobs.BaseResourceGroupDestroyJob
import de.solidblocks.cloud.controller.providers.ProviderCredentialsService
import de.solidblocks.cloud.model.environments.EnvironmentEntity
import de.solidblocks.cloud.model.environments.EnvironmentStatus
import de.solidblocks.cloud.model.environments.EnvironmentsRepository
import de.solidblocks.cloud.model.status.ParentStatusReference
import org.springframework.context.ApplicationContext
import org.springframework.stereotype.Component
import java.util.UUID

@Component
class EnvironmentDestroyJob(
    applicationContext: ApplicationContext,
    repository: EnvironmentsRepository,
    val service: EnvironmentService,
) : BaseResourceGroupDestroyJob<EnvironmentEntity, EnvironmentId, EnvironmentResourceId, EnvironmentStatus>(
        applicationContext,
        repository,
        EnvironmentDestroyJob::class,
        EnvironmentStatus.idle,
        EnvironmentStatus.working,
        EnvironmentStatus.error,
    ) {
    override fun createResourceGroup(entity: EnvironmentEntity) = service.createResourceGroup(entity)

    override fun parentEntity(entity: EnvironmentEntity): ParentStatusReference<*>? = null

    override fun credentials(entity: EnvironmentEntity) =
        applicationContext.getBean(ProviderCredentialsService::class.java).forEnvironment(entity.id)

    override fun entityId(uuid: UUID) = EnvironmentId(uuid)

    override fun afterDestroy(
        entity: EnvironmentEntity,
        skipped: List<BaseInfrastructureResource<*>>,
    ) {
        service.markDeleted(entity, skipped)
    }
}
