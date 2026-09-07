package de.solidblocks.cloud.backend.server

import de.solidblocks.base.entities.ServerId
import de.solidblocks.base.entities.ServerResourceId
import de.solidblocks.cloud.controller.jobs.BaseResourceGroupDiffJob
import de.solidblocks.cloud.controller.providers.ProviderCredentialsService
import de.solidblocks.cloud.model.servers.EnvironmentServerEntity
import de.solidblocks.cloud.model.servers.EnvironmentServersRepository
import de.solidblocks.cloud.model.servers.ServerStatus
import de.solidblocks.cloud.model.status.ParentStatusReference
import org.springframework.context.ApplicationContext
import org.springframework.stereotype.Component
import java.util.UUID

/**
 * Reconciles the machine a server is at its provider. A deployment references the machine only
 * through a lookup and its jobs are gated on this server being ok, so the machine's lifetime is
 * owned here. Whether the machine answers is [ServerHealthCheckJob]'s question.
 */
@Component
class ServerDiffJob(
    applicationContext: ApplicationContext,
    repository: EnvironmentServersRepository,
    val service: ServerService,
) : BaseResourceGroupDiffJob<EnvironmentServerEntity, ServerId, ServerResourceId, ServerStatus>(
        applicationContext,
        repository,
        ServerDiffJob::class,
        ServerStatus.idle,
        ServerStatus.pending,
        ServerStatus.working,
        ServerStatus.error,
    ) {
    override fun createResourceGroup(entity: EnvironmentServerEntity) = service.createResourceGroup(entity)

    /**
     * A server with a delete request belongs to [ServerDestroyJob]: a diff would find the machine
     * the destroy removed missing and build it again. [ServerService.requestDeletion] stops this
     * job; this is the backstop.
     */
    override fun isRetired(entity: EnvironmentServerEntity) = entity.deletionRequested != null

    override fun parentEntity(entity: EnvironmentServerEntity): ParentStatusReference<*>? = null

    override fun credentials(entity: EnvironmentServerEntity) =
        applicationContext.getBean(ProviderCredentialsService::class.java).forServer(entity.id)

    override fun entityId(uuid: UUID) = ServerId(uuid)

    /**
     * Applies only what was not applied before: a server with no status yet, or one still pending
     * its first successful apply. Anything further along is left to the next status change. A
     * `working` server never gets here, because the base class does not diff one.
     */
    override fun onDiff(
        entity: EnvironmentServerEntity,
        currentStatus: ServerStatus?,
    ) {
        if (currentStatus != null && currentStatus != ServerStatus.pending) {
            logger.info { "not applying ${entity.logText()}, it is '$currentStatus'" }
            return
        }

        jobManager.scheduleOneShot(entity, ServerApplyJob::class.java)
    }
}
