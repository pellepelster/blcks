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

/**
 * Health check for tenants, reporting healthy unconditionally - a tenant has no endpoint of its
 * own to probe. It exists so the console shows a health, rather than the `unknown` an entity
 * without any health row keeps forever. See [TenantDiffJob] for the same reasoning on status.
 */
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

    /** A tenant is the root of the entity tree, so this check has nothing to wait for. */
    override fun parentEntity(entity: TenantEntity): ParentStatusReference<*>? = null

    override fun entityId(uuid: UUID) = TenantId(uuid)
}
