package de.solidblocks.cloud.backend.environment

import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.EnvironmentResourceId
import de.solidblocks.cloud.controller.jobs.BaseResourceGroupApplyJob
import de.solidblocks.cloud.controller.providers.ProviderCredentialsService
import de.solidblocks.cloud.controller.providers.aws.AwsProviderService
import de.solidblocks.cloud.model.environments.EnvironmentEntity
import de.solidblocks.cloud.model.environments.EnvironmentStatus
import de.solidblocks.cloud.model.environments.EnvironmentsRepository
import de.solidblocks.cloud.model.status.ParentStatusReference
import org.springframework.context.ApplicationContext
import org.springframework.stereotype.Component
import java.util.UUID

/** Applies the network an environment provisions, scheduled as a one-shot by [EnvironmentDiffJob]. */
@Component
class EnvironmentApplyJob(
    applicationContext: ApplicationContext,
    repository: EnvironmentsRepository,
    val service: EnvironmentService,
) : BaseResourceGroupApplyJob<EnvironmentEntity, EnvironmentId, EnvironmentResourceId, EnvironmentStatus>(
        applicationContext,
        repository,
        EnvironmentApplyJob::class,
        EnvironmentStatus.ok,
        EnvironmentStatus.working,
        EnvironmentStatus.error,
    ) {
    override fun createResourceGroup(entity: EnvironmentEntity) = service.createResourceGroup(entity)

    /**
     * An environment whose delete was asked for is [EnvironmentDestroyJob]'s from then on. An apply
     * that still fires on it would create what the destroy is taking down, so it removes itself.
     */
    override fun isDeletionRequested(entity: EnvironmentEntity) = entity.deletionRequested != null

    override fun parentEntity(entity: EnvironmentEntity): ParentStatusReference<*>? = null

    override fun credentials(entity: EnvironmentEntity) =
        applicationContext.getBean(ProviderCredentialsService::class.java).forEnvironment(entity.id)

    override fun runAttributes(entity: EnvironmentEntity) =
        listOf(applicationContext.getBean(AwsProviderService::class.java).accessKeySink(entity.id))

    override fun entityId(uuid: UUID) = EnvironmentId(uuid)
}
