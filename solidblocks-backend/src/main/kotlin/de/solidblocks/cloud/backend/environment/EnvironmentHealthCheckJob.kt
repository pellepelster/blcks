package de.solidblocks.cloud.backend.environment

import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.backend.jobs.BaseHealthCheckJob
import de.solidblocks.cloud.model.entities.EnvironmentId
import de.solidblocks.cloud.model.entities.TenantId
import de.solidblocks.cloud.model.entities.logText
import de.solidblocks.cloud.model.environments.EnvironmentEntity
import de.solidblocks.cloud.model.environments.EnvironmentsRepository
import de.solidblocks.cloud.model.tenants.TenantEntity
import de.solidblocks.cloud.model.tenants.TenantsRepository
import org.quartz.JobDataMap
import org.springframework.context.ApplicationContext
import org.springframework.stereotype.Component
import java.util.UUID

@Component
class EnvironmentHealthCheckJob(
    applicationContext: ApplicationContext,
    repository: EnvironmentsRepository,
) : BaseHealthCheckJob<EnvironmentEntity, EnvironmentId>(
        applicationContext,
        repository,
        EnvironmentHealthCheckJob::class,
    ) {
    override fun healthCheck(
        entity: EnvironmentEntity,
        jobData: JobDataMap,
    ): HealthStatus = HealthStatus.healthy

    override fun parentEntity(entity: EnvironmentEntity) = null

    override fun onHealthy(entity: EnvironmentEntity) {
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

    override fun entityId(uuid: UUID) = EnvironmentId(uuid)
}
