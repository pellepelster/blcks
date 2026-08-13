package de.solidblocks.cloud.backend.tenant

import de.solidblocks.cloud.api.resources.ResourceGroup
import de.solidblocks.cloud.backend.jobs.BaseResourceGroupDiffJob
import de.solidblocks.cloud.model.ModelConstants.tenantResourceId
import de.solidblocks.cloud.model.entities.TenantId
import de.solidblocks.cloud.model.entities.TenantName
import de.solidblocks.cloud.model.entities.TenantResourceId
import de.solidblocks.cloud.model.status.ParentStatusReference
import de.solidblocks.cloud.model.tenants.TenantEntity
import de.solidblocks.cloud.model.tenants.TenantStatus
import de.solidblocks.cloud.model.tenants.TenantsRepository
import org.quartz.JobDataMap
import org.springframework.context.ApplicationContext
import org.springframework.stereotype.Component
import java.util.UUID

@Component
class TenantDiffJob(
    applicationContext: ApplicationContext,
    repository: TenantsRepository,
    val service: TenantsService,
) : BaseResourceGroupDiffJob<TenantEntity, TenantId, TenantName, TenantResourceId, TenantStatus>(
        applicationContext,
        repository,
        TenantDiffJob::class,
        TenantStatus.ok,
        TenantStatus.pending,
        TenantStatus.error,
    ) {
    override fun createResourceGroup(entity: TenantEntity) = ResourceGroup("tenant-${tenantResourceId(entity)}")

    override fun parentEntity(entity: TenantEntity): ParentStatusReference<*>? = null

    override fun afterFirstDiff(entity: TenantEntity) {
    }

    override fun entityId(uuid: UUID) = TenantId(uuid)

    override fun onStatusChange(
        entity: TenantEntity,
        oldStatus: TenantStatus?,
        newStatus: TenantStatus,
        jobData: JobDataMap,
    ) {
        // jobManager.scheduleOneShot(entity, TenantApplyJob::class.java)
    }

    override fun onDiff(
        entity: TenantEntity,
        currentStatus: TenantStatus?,
    ) {
        // jobManager.scheduleOneShot(entity, TenantApplyJob::class.java)
    }
}
