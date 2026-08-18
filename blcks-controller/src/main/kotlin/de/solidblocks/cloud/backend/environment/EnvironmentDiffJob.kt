package de.solidblocks.cloud.backend.environment

import de.solidblocks.cloud.api.resources.ResourceGroup
import de.solidblocks.cloud.backend.jobs.BaseResourceGroupDiffJob
import de.solidblocks.cloud.model.ModelConstants.environmentResourceId
import de.solidblocks.cloud.model.entities.EnvironmentId
import de.solidblocks.cloud.model.entities.EnvironmentName
import de.solidblocks.cloud.model.entities.EnvironmentResourceId
import de.solidblocks.cloud.model.environments.EnvironmentEntity
import de.solidblocks.cloud.model.environments.EnvironmentStatus
import de.solidblocks.cloud.model.environments.EnvironmentsRepository
import de.solidblocks.cloud.model.status.ParentStatusReference
import org.springframework.context.ApplicationContext
import org.springframework.stereotype.Component
import java.util.UUID

@Component
class EnvironmentDiffJob(
    applicationContext: ApplicationContext,
    repository: EnvironmentsRepository,
    val service: EnvironmentService,
) : BaseResourceGroupDiffJob<EnvironmentEntity, EnvironmentId, EnvironmentName, EnvironmentResourceId, EnvironmentStatus>(
        applicationContext,
        repository,
        EnvironmentDiffJob::class,
        EnvironmentStatus.ok,
        EnvironmentStatus.pending,
        EnvironmentStatus.error,
    ) {
    override fun createResourceGroup(entity: EnvironmentEntity) = ResourceGroup("environment-${environmentResourceId(entity)}")

    override fun parentEntity(entity: EnvironmentEntity): ParentStatusReference<*>? = null

    override fun entityId(uuid: UUID) = EnvironmentId(uuid)

    // An environment owns no provisioned infrastructure of its own - its servers do - so its
    // resource group is empty and the diff never has changes to act on.
    override fun onDiff(
        entity: EnvironmentEntity,
        currentStatus: EnvironmentStatus?,
    ) {
    }
}
