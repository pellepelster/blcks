package de.solidblocks.cloud.backend.server

import de.solidblocks.cloud.backend.jobs.BaseHealthCheckJob
import de.solidblocks.cloud.model.entities.ServerId
import de.solidblocks.cloud.model.entities.logText
import de.solidblocks.cloud.model.servers.ServerEntity
import de.solidblocks.cloud.model.servers.ServersRepository
import de.solidblocks.cloud.model.status.EntityHealthStatus
import org.quartz.JobDataMap
import org.springframework.context.ApplicationContext
import org.springframework.stereotype.Component
import java.util.UUID

@Component
class ServerHealthCheckJob(
    applicationContext: ApplicationContext,
    repository: ServersRepository,
) : BaseHealthCheckJob<ServerEntity, ServerId>(
        applicationContext,
        repository,
        ServerHealthCheckJob::class,
    ) {
    override fun healthCheck(
        entity: ServerEntity,
        jobData: JobDataMap,
    ): EntityHealthStatus = EntityHealthStatus.healthy

    override fun parentEntity(entity: ServerEntity) = null

    override fun onHealthy(entity: ServerEntity) {
        logger.info { "${entity.logText()} changed to healthy, triggering downstream jobs" }
        /*
        entity.environments.forEach {
            applicationContext.getBean(EnvironmentService::class.java).get(it.id, adminPermissions())?.let {
                jobManager.scheduleOneShot(it, EnvironmentDiffJob::class.java)
            }
        }
        entity.resourceGroups.forEach {
            applicationContext.getBean(EnvironmentService::class.java).get(it.id, adminPermissions())?.let {
                jobManager.scheduleOneShot(it, ResourceGroupDiffJob::class.java)
            }
        }*/
    }

    override fun entityId(uuid: UUID) = ServerId(uuid)
}
