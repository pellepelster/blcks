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

/**
 * Destroys what an environment provisions - its network, its bucket - once its delete was asked
 * for, and marks the environment deleted when everything that could go is gone. Scheduled by
 * [EnvironmentService.requestDeletion] in place of the diff, apply and health check jobs, and again
 * after a restart for an environment still mid-way; it recurs until the destroy went through and
 * retires itself once the row says it did.
 *
 * The servers and deployments the environment held are gone by now - the repository refuses the
 * request while either is still there - so this only has to take down what the environment itself
 * provisions.
 */
@Component
class EnvironmentDestroyJob(
    applicationContext: ApplicationContext,
    repository: EnvironmentsRepository,
    val service: EnvironmentService,
) : BaseResourceGroupDestroyJob<EnvironmentEntity, EnvironmentId, EnvironmentResourceId, EnvironmentStatus>(
        applicationContext,
        repository,
        EnvironmentDestroyJob::class,
        EnvironmentStatus.ok,
        EnvironmentStatus.working,
        EnvironmentStatus.error,
    ) {
    override fun createResourceGroup(entity: EnvironmentEntity) = service.createResourceGroup(entity)

    /** Done once the row says so; a run that fires after that has nothing left to do. */
    override fun isRetired(entity: EnvironmentEntity) = entity.deleted != null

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
