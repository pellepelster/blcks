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
import java.util.UUID

/** Applies the network an environment provisions, scheduled as a one-shot by [EnvironmentDiffJob]. */
class EnvironmentApplyJob(
    applicationContext: ApplicationContext,
    repository: EnvironmentsRepository,
    val service: EnvironmentService,
) : BaseResourceGroupApplyJob<EnvironmentEntity, EnvironmentId, EnvironmentResourceId, EnvironmentStatus>(
        applicationContext,
        repository,
        EnvironmentApplyJob::class,
        EnvironmentStatus.ok,
        EnvironmentStatus.error,
    ) {
    override fun createResourceGroup(entity: EnvironmentEntity) = service.createResourceGroup(entity)

    override fun parentEntity(entity: EnvironmentEntity): ParentStatusReference<*>? = null

    override fun credentials(entity: EnvironmentEntity) =
        applicationContext.getBean(ProviderCredentialsService::class.java).forEnvironment(entity.id)

    // AWS hands out the secret half of an access key only at creation, so the run is given
    // somewhere to put it before it creates the IAM user that writes to the environment's bucket.
    override fun runAttributes(entity: EnvironmentEntity) =
        listOf(applicationContext.getBean(AwsProviderService::class.java).accessKeySink(entity.id))

    override fun entityId(uuid: UUID) = EnvironmentId(uuid)
}
