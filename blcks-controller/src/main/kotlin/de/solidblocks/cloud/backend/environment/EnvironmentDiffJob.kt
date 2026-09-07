package de.solidblocks.cloud.backend.environment

import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.EnvironmentResourceId
import de.solidblocks.cloud.controller.jobs.BaseResourceGroupDiffJob
import de.solidblocks.cloud.controller.providers.ProviderCredentialsService
import de.solidblocks.cloud.model.environments.EnvironmentEntity
import de.solidblocks.cloud.model.environments.EnvironmentStatus
import de.solidblocks.cloud.model.environments.EnvironmentsRepository
import de.solidblocks.cloud.model.status.ParentStatusReference
import org.springframework.context.ApplicationContext
import org.springframework.stereotype.Component
import java.util.UUID

/**
 * Reconciles the network an environment's servers share at their provider. The group is empty
 * until the environment has a server on a provider that has networks, so an environment without
 * servers is simply ok.
 */
@Component
class EnvironmentDiffJob(
    applicationContext: ApplicationContext,
    repository: EnvironmentsRepository,
    val service: EnvironmentService,
) : BaseResourceGroupDiffJob<EnvironmentEntity, EnvironmentId, EnvironmentResourceId, EnvironmentStatus>(
        applicationContext,
        repository,
        EnvironmentDiffJob::class,
        EnvironmentStatus.ok,
        EnvironmentStatus.pending,
        EnvironmentStatus.working,
        EnvironmentStatus.error,
    ) {
    override fun createResourceGroup(entity: EnvironmentEntity) = service.createResourceGroup(entity)

    /**
     * An environment whose delete was asked for is [EnvironmentDestroyJob]'s from then on: a diff
     * would find what the destroy removed missing and create it again.
     * [EnvironmentService.requestDeletion] stops this job; this is the backstop for a stop that
     * missed it.
     */
    override fun isRetired(entity: EnvironmentEntity) = entity.deletionRequested != null

    override fun parentEntity(entity: EnvironmentEntity): ParentStatusReference<*>? = null

    override fun credentials(entity: EnvironmentEntity) =
        applicationContext.getBean(ProviderCredentialsService::class.java).forEnvironment(entity.id)

    override fun entityId(uuid: UUID) = EnvironmentId(uuid)

    /**
     * Applies on every change, whatever the status: the group grows after the environment is
     * already ok - its first server on a new provider brings a network to create - so gating on
     * the first apply, as servers do, would leave that network unprovisioned.
     */
    override fun onDiff(
        entity: EnvironmentEntity,
        currentStatus: EnvironmentStatus?,
    ) {
        jobManager.scheduleOneShot(entity, EnvironmentApplyJob::class.java)
    }
}
