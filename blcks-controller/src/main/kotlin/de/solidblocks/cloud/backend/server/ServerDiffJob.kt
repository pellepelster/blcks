package de.solidblocks.cloud.backend.server

import de.solidblocks.base.entities.ServerId
import de.solidblocks.base.entities.ServerResourceId
import de.solidblocks.cloud.backend.deployment.DeploymentService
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
    override fun isDeletionRequested(entity: EnvironmentServerEntity) = entity.deletionRequested != null

    /**
     * A destroy taking a deployment off this machine locks on the machine, and so does this job.
     * Both tick at the diff interval, so a diff that fires inside the destroy's window would win
     * the lock every time and starve it. The diff has nothing to add while a deployment is going
     * anyway, and resumes on the tick after the last one is gone.
     */
    override fun skip(entity: EnvironmentServerEntity) =
        applicationContext
            .getBean(DeploymentService::class.java)
            .deploymentsToDestroy(entity.id)
            .takeIf { it.isNotEmpty() }
            ?.let { "a deployment is being taken off the machine (${it.joinToString { deployment -> deployment.logText() }})" }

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
