package de.solidblocks.cloud.backend.server

import de.solidblocks.base.entities.ServerId
import de.solidblocks.base.entities.ServerResourceId
import de.solidblocks.cloud.api.resources.BaseInfrastructureResource
import de.solidblocks.cloud.controller.jobs.BaseResourceGroupDestroyJob
import de.solidblocks.cloud.controller.providers.ProviderCredentialsService
import de.solidblocks.cloud.model.servers.EnvironmentServerEntity
import de.solidblocks.cloud.model.servers.EnvironmentServersRepository
import de.solidblocks.cloud.model.servers.ServerStatus
import de.solidblocks.cloud.model.status.ParentStatusReference
import org.springframework.context.ApplicationContext
import org.springframework.stereotype.Component
import java.util.UUID

/**
 * Destroys the machine a server provisions once its delete was asked for, and marks the server
 * deleted when it is gone. [ServerService.requestDeletion] schedules it in place of the other jobs,
 * and a restart schedules it again. It recurs until the destroy went through and then retires
 * itself.
 *
 * Every run asks again whether a service still runs on the machine, see [destroyAllowed].
 */
@Component
class ServerDestroyJob(
    applicationContext: ApplicationContext,
    repository: EnvironmentServersRepository,
    val service: ServerService,
) : BaseResourceGroupDestroyJob<EnvironmentServerEntity, ServerId, ServerResourceId, ServerStatus>(
        applicationContext,
        repository,
        ServerDestroyJob::class,
        ServerStatus.idle,
        ServerStatus.working,
        ServerStatus.error,
    ) {
    override fun createResourceGroup(entity: EnvironmentServerEntity) = service.createResourceGroup(entity)

    /** Done once the row says so; a run that fires after that has nothing left to do. */
    override fun isRetired(entity: EnvironmentServerEntity) = entity.deleted != null

    /**
     * Holds the destroy back while a service still runs on the machine.
     * [de.solidblocks.cloud.model.servers.ServersRepository.requestDeletion] refuses a request
     * under an active deployment, but that is one check at request time and this job runs from then
     * until the machine is gone; a deployment that landed in between would have its machine taken
     * apart underneath it.
     *
     * Skips rather than retires: the machine is still meant to go, so the run after that deployment
     * is deleted takes it.
     */
    override fun destroyAllowed(entity: EnvironmentServerEntity): Boolean {
        if (!service.hasActiveDeployments(entity.id)) {
            return true
        }

        logger.warn { "not destroying ${entity.logText()}, a service is still deployed on it" }
        return false
    }

    override fun parentEntity(entity: EnvironmentServerEntity): ParentStatusReference<*>? = null

    override fun credentials(entity: EnvironmentServerEntity) =
        applicationContext.getBean(ProviderCredentialsService::class.java).forServer(entity.id)

    override fun entityId(uuid: UUID) = ServerId(uuid)

    override fun afterDestroy(
        entity: EnvironmentServerEntity,
        skipped: List<BaseInfrastructureResource<*>>,
    ) {
        service.markDeleted(entity, skipped)
    }
}
