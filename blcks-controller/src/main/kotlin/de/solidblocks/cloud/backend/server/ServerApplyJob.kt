package de.solidblocks.cloud.backend.server

import de.solidblocks.base.entities.ServerId
import de.solidblocks.base.entities.ServerResourceId
import de.solidblocks.cloud.api.resources.ResourceGroup
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.controller.jobs.BaseResourceGroupApplyJob
import de.solidblocks.cloud.controller.providers.ProviderCredentialsService
import de.solidblocks.cloud.model.servers.EnvironmentServerEntity
import de.solidblocks.cloud.model.servers.EnvironmentServersRepository
import de.solidblocks.cloud.model.servers.ServerStatus
import de.solidblocks.cloud.model.status.ParentStatusReference
import org.springframework.context.ApplicationContext
import org.springframework.stereotype.Component
import java.time.Instant
import java.util.UUID

/**
 * Applies the machine a server provisions, scheduled as a one-shot by [ServerDiffJob]. The applied
 * addresses reach the entity through the machine resource's callback, so only the status is
 * written back here.
 */
@Component
class ServerApplyJob(
    applicationContext: ApplicationContext,
    repository: EnvironmentServersRepository,
    val service: ServerService,
) : BaseResourceGroupApplyJob<EnvironmentServerEntity, ServerId, ServerResourceId, ServerStatus>(
        applicationContext,
        repository,
        ServerApplyJob::class,
        ServerStatus.idle,
        ServerStatus.working,
        ServerStatus.error,
    ) {
    /**
     * When this run read the world, stamped onto the server after a successful apply as what its
     * connect peer list is at least as new as.
     *
     * The start, not the end: a device enrolled during the run is not in what it applied. One job
     * instance per fire, so this needs no locking.
     */
    private var startedAt: Instant? = null

    override fun createResourceGroup(entity: EnvironmentServerEntity): ResourceGroup {
        // Before the group is built, and so before the roles block reads the peers: a device
        // created before this instant is certainly in what the run goes on to apply. Reading the
        // clock afterwards could name a device the run had already looked past.
        startedAt = Instant.now()
        return service.createResourceGroup(entity)
    }

    /**
     * A server with a delete request belongs to [ServerDestroyJob]. An apply that still fires on it
     * would build the machine the destroy is taking down, so it removes itself.
     */
    override fun isDeletionRequested(entity: EnvironmentServerEntity) = entity.deletionRequested != null

    /**
     * The same machine lock the destroy of a deployment on this server takes; see [ServerDiffJob].
     * An apply queued before the delete was asked for stands aside rather than provisioning the
     * machine a destroy is emptying.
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
     * The deployments on this server are gated on it being ok, so a successful apply unblocks them
     * and scheduling their applies here saves a diff tick. Deferred past the unlock, so the ok
     * status is written before their parent gate reads it.
     */
    override fun afterApply(entity: EnvironmentServerEntity) {
        // Only a run that got here applied cleanly, so this is the point at which the machine is
        // known to be running the peer list this run read. A run that found nothing to change
        // stamps too: the machine is running that list either way, and without it a machine that
        // is already correct would never be reported as ready.
        startedAt?.let { service.updateWireguardPeersApplied(entity.id, it) }

        afterUnlock {
            applicationContext.getBean(DeploymentService::class.java).scheduleApplies(entity.id)
        }
    }
}
