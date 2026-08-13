package de.solidblocks.cloud.backend.server

import de.solidblocks.cloud.backend.jobs.BaseResourceGroupDiffJob
import de.solidblocks.cloud.model.entities.ServerId
import de.solidblocks.cloud.model.entities.ServerName
import de.solidblocks.cloud.model.entities.ServerResourceId
import de.solidblocks.cloud.model.servers.EnvironmentServerEntity
import de.solidblocks.cloud.model.servers.EnvironmentServersRepository
import de.solidblocks.cloud.model.servers.ServerStatus
import de.solidblocks.cloud.model.status.ParentStatusReference
import org.quartz.JobDataMap
import org.springframework.context.ApplicationContext
import org.springframework.stereotype.Component
import java.util.UUID

@Component
class ServerDiffJob(
    applicationContext: ApplicationContext,
    repository: EnvironmentServersRepository,
    val service: ServersService,
) : BaseResourceGroupDiffJob<EnvironmentServerEntity, ServerId, ServerName, ServerResourceId, ServerStatus>(
        applicationContext,
        repository,
        ServerDiffJob::class,
        ServerStatus.ok,
        ServerStatus.pending,
        ServerStatus.error,
    ) {
    override fun createResourceGroup(entity: EnvironmentServerEntity) = service.createResourceGroup(entity)

    override fun parentEntity(entity: EnvironmentServerEntity): ParentStatusReference<*>? = null

    override fun afterFirstDiff(entity: EnvironmentServerEntity) {
    }

    override fun entityId(uuid: UUID) = ServerId(uuid)

    override fun onStatusChange(
        entity: EnvironmentServerEntity,
        oldStatus: ServerStatus?,
        newStatus: ServerStatus,
        jobData: JobDataMap,
    ) {
        // jobManager.scheduleOneShot(entity, TenantApplyJob::class.java)
    }

    override fun onDiff(
        entity: EnvironmentServerEntity,
        currentStatus: ServerStatus?,
    ) {
        jobManager.scheduleOneShot(entity, ServerApplyJob::class.java)
    }
}
