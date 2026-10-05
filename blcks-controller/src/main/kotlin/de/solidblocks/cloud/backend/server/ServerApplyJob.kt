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
import de.solidblocks.cloud.model.status.asStatusParent
import org.springframework.context.ApplicationContext
import org.springframework.stereotype.Component
import java.time.Instant
import java.util.UUID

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
    private var startedAt: Instant? = null

    override fun createResourceGroup(entity: EnvironmentServerEntity): ResourceGroup {
        startedAt = Instant.now()
        return service.createResourceGroup(entity)
    }

    override fun skipReason(entity: EnvironmentServerEntity): String? {
        val leaving = applicationContext.getBean(DeploymentService::class.java).deploymentsToDestroy(entity.id)
        if (leaving.isEmpty()) {
            return null
        }

        return "a deployment is being taken off the machine (${leaving.joinToString { deployment -> deployment.logText() }})"
    }

    override fun parentEntity(entity: EnvironmentServerEntity): ParentStatusReference<*> = entity.environment.asStatusParent()

    override fun credentials(entity: EnvironmentServerEntity) =
        applicationContext.getBean(ProviderCredentialsService::class.java).forServer(entity.id)

    override fun entityId(uuid: UUID) = ServerId(uuid)

    override fun afterApply(entity: EnvironmentServerEntity) {
        startedAt?.let { service.updateWireguardPeersApplied(entity.id, it) }

        afterUnlock {
            applicationContext.getBean(DeploymentService::class.java).scheduleApplies(entity.id)
            service.scheduleMaintenanceCheck(entity)
        }
    }
}
