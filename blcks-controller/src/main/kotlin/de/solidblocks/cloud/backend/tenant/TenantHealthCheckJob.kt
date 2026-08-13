package de.solidblocks.cloud.backend.tenant

import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.backend.jobs.BaseHealthCheckJob
import de.solidblocks.cloud.model.entities.TenantId
import de.solidblocks.cloud.model.entities.logText
import de.solidblocks.cloud.model.status.ParentStatusReference
import de.solidblocks.cloud.model.tenants.TenantEntity
import de.solidblocks.cloud.model.tenants.TenantsRepository
import org.quartz.JobDataMap
import org.springframework.context.ApplicationContext
import org.springframework.stereotype.Component
import java.util.UUID

@Component
class TenantHealthCheckJob(
    applicationContext: ApplicationContext,
    repository: TenantsRepository,
) : BaseHealthCheckJob<TenantEntity, TenantId>(
        applicationContext,
        repository,
        TenantHealthCheckJob::class,
    ) {
    override fun healthCheck(
        entity: TenantEntity,
        jobData: JobDataMap,
    ): HealthStatus = HealthStatus.healthy

    override fun parentEntity(entity: TenantEntity): ParentStatusReference<*>? = null

    override fun onHealthy(entity: TenantEntity) {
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

    override fun entityId(uuid: UUID) = TenantId(uuid)
}
