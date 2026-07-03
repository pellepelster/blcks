package de.solidblocks.cloud.backend.server

import de.solidblocks.cloud.api.resources.ResourceGroup
import de.solidblocks.cloud.backend.jobs.BaseResourceGroupDiffJob
import de.solidblocks.cloud.backend.tenant.TenantsService
import de.solidblocks.cloud.model.entities.ServerId
import de.solidblocks.cloud.model.entities.ServerName
import de.solidblocks.cloud.model.entities.ServerResourceId
import de.solidblocks.cloud.model.entities.ServiceName
import de.solidblocks.cloud.model.entities.TenantId
import de.solidblocks.cloud.model.servers.ServerEntity
import de.solidblocks.cloud.model.servers.ServersRepository
import de.solidblocks.cloud.model.status.EntityStatus
import de.solidblocks.cloud.model.tenants.TenantEntity
import de.solidblocks.cloud.model.tenants.TenantsRepository
import org.quartz.JobDataMap
import org.springframework.context.ApplicationContext
import org.springframework.stereotype.Component
import java.util.UUID

@Component
class ServerDiffJob(
    applicationContext: ApplicationContext,
    repository: ServersRepository,
    val service: ServersService,
) : BaseResourceGroupDiffJob<ServerEntity, ServerId, ServerName, ServerResourceId>(
    applicationContext,
    repository,
    ServerDiffJob::class,
) {
    override fun createResourceGroup(entity: ServerEntity) = ResourceGroup()

    override fun parentEntity(entity: ServerEntity) = null

    override fun afterFirstDiff(entity: ServerEntity) {
    }

    override fun entityId(uuid: UUID) = ServerId(uuid)

    override fun onStatusChange(
        entity: ServerEntity,
        oldStatus: EntityStatus,
        newStatus: EntityStatus,
        jobData: JobDataMap,
    ) {
        // jobManager.scheduleOneShot(entity, TenantApplyJob::class.java)
    }

    override fun onDiff(
        entity: ServerEntity,
        currentStatus: EntityStatus,
    ) {
        // jobManager.scheduleOneShot(entity, TenantApplyJob::class.java)
    }
}
