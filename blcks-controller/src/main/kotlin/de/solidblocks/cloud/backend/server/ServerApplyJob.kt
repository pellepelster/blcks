package de.solidblocks.cloud.backend.server

import de.solidblocks.base.entities.ServerId
import de.solidblocks.base.entities.ServerResourceId
import de.solidblocks.cloud.controller.jobs.BaseResourceGroupApplyJob
import de.solidblocks.cloud.controller.providers.ProviderCredentialsService
import de.solidblocks.cloud.model.servers.EnvironmentServerEntity
import de.solidblocks.cloud.model.servers.EnvironmentServersRepository
import de.solidblocks.cloud.model.servers.ServerStatus
import de.solidblocks.cloud.model.status.ParentStatusReference
import org.springframework.context.ApplicationContext
import java.util.UUID

/**
 * Applies the machine a server provisions, scheduled as a one-shot by [ServerDiffJob]. The applied
 * addresses reach the entity through the machine resource's own callback, so nothing is written
 * back here beyond the status.
 */
class ServerApplyJob(
    applicationContext: ApplicationContext,
    repository: EnvironmentServersRepository,
    val service: ServerService,
) : BaseResourceGroupApplyJob<EnvironmentServerEntity, ServerId, ServerResourceId, ServerStatus>(
        applicationContext,
        repository,
        ServerApplyJob::class,
        ServerStatus.ok,
        ServerStatus.error,
    ) {
    override fun createResourceGroup(entity: EnvironmentServerEntity) = service.createResourceGroup(entity)

    override fun parentEntity(entity: EnvironmentServerEntity): ParentStatusReference<*>? = null

    override fun credentials(entity: EnvironmentServerEntity) =
        applicationContext.getBean(ProviderCredentialsService::class.java).forServer(entity.id)

    override fun entityId(uuid: UUID) = ServerId(uuid)
}
