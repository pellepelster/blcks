package de.solidblocks.cloud.backend.server

import de.solidblocks.cloud.backend.jobs.BaseResourceGroupApplyJob
import de.solidblocks.cloud.model.entities.ServerId
import de.solidblocks.cloud.model.entities.ServerName
import de.solidblocks.cloud.model.entities.ServerResourceId
import de.solidblocks.cloud.model.servers.EnvironmentServerEntity
import de.solidblocks.cloud.model.servers.EnvironmentServersRepository
import de.solidblocks.cloud.model.servers.ServerStatus
import de.solidblocks.cloud.model.status.ParentStatusReference
import org.quartz.JobDataMap
import org.springframework.context.ApplicationContext
import java.util.UUID

class ServerApplyJob(
    applicationContext: ApplicationContext,
    repository: EnvironmentServersRepository,
    val service: ServersService,
) : BaseResourceGroupApplyJob<EnvironmentServerEntity, ServerId, ServerName, ServerResourceId, ServerStatus>(
        applicationContext,
        repository,
        ServerApplyJob::class,
        ServerStatus.ok,
        ServerStatus.error,
    ) {
    override fun parentEntity(entity: EnvironmentServerEntity): ParentStatusReference<*>? = null

    override fun entityId(uuid: UUID) = ServerId(uuid)

    override fun onStatusChange(
        entity: EnvironmentServerEntity,
        oldStatus: ServerStatus?,
        newStatus: ServerStatus,
        jobData: JobDataMap,
    ) {
        jobManager.scheduleOneShot(entity, ServerHealthCheckJob::class.java)
    }

    override fun createResourceGroup(entity: EnvironmentServerEntity) = service.createResourceGroup(entity)
}
