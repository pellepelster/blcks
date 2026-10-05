package de.solidblocks.cloud.controller.tenant

import de.solidblocks.base.SolidblocksTenantsConfiguration
import de.solidblocks.base.entities.TenantId
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.controller.jobs.BaseHealthCheckJob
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
    jobConfiguration: SolidblocksTenantsConfiguration,
) : BaseHealthCheckJob<TenantEntity, TenantId>(
        applicationContext,
        repository,
        TenantHealthCheckJob::class,
        jobConfiguration,
    ) {
    override fun healthCheck(
        entity: TenantEntity,
        jobData: JobDataMap,
    ): HealthStatus = HealthStatus.healthy

    override fun parentEntity(entity: TenantEntity): ParentStatusReference<*>? = null

    override fun entityId(uuid: UUID) = TenantId(uuid)
}
