package de.solidblocks.cloud.controller.tenant

import de.solidblocks.base.entities.TenantId
import de.solidblocks.cloud.controller.jobs.BaseEntityStatusJob
import de.solidblocks.cloud.model.status.ParentStatusReference
import de.solidblocks.cloud.model.tenants.TenantEntity
import de.solidblocks.cloud.model.tenants.TenantStatus
import de.solidblocks.cloud.model.tenants.TenantsRepository
import org.quartz.JobDataMap
import org.springframework.context.ApplicationContext
import org.springframework.stereotype.Component
import java.util.UUID

/**
 * Status job for tenants, reporting [TenantStatus.idle] unconditionally.
 *
 * A tenant owns no provisioned infrastructure of its own, so there is nothing to diff. Without a
 * status job it would stay `unknown`, which the console reads as broken. Replace [entityStatus]
 * with a real diff once a tenant gains reconcilable state.
 *
 * Runs on every status, so it also recovers an entity from `error`.
 */
@Component
class TenantDiffJob(
    applicationContext: ApplicationContext,
    repository: TenantsRepository,
) : BaseEntityStatusJob<TenantEntity, TenantId, TenantStatus>(
        applicationContext,
        repository,
        TenantDiffJob::class,
        TenantStatus.error,
    ) {
    override fun entityStatus(
        entity: TenantEntity,
        currentStatus: TenantStatus?,
        jobData: JobDataMap,
    ) = TenantStatus.idle

    override fun parentEntity(entity: TenantEntity): ParentStatusReference<*>? = null

    override fun entityId(uuid: UUID) = TenantId(uuid)
}
