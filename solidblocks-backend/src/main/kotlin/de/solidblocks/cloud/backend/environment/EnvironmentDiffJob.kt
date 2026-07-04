package de.solidblocks.cloud.backend.environment

import de.solidblocks.cloud.api.resources.ResourceGroup
import de.solidblocks.cloud.backend.jobs.BaseResourceGroupDiffJob
import de.solidblocks.cloud.backend.tenant.TenantsService
import de.solidblocks.cloud.model.entities.EnvironmentId
import de.solidblocks.cloud.model.entities.EnvironmentName
import de.solidblocks.cloud.model.entities.EnvironmentResourceId
import de.solidblocks.cloud.model.entities.TenantId
import de.solidblocks.cloud.model.entities.TenantName
import de.solidblocks.cloud.model.entities.TenantResourceId
import de.solidblocks.cloud.model.environments.EnvironmentEntity
import de.solidblocks.cloud.model.environments.EnvironmentsRepository
import de.solidblocks.cloud.model.status.EntityStatus
import de.solidblocks.cloud.model.tenants.TenantEntity
import de.solidblocks.cloud.model.tenants.TenantsRepository
import org.quartz.JobDataMap
import org.springframework.context.ApplicationContext
import org.springframework.stereotype.Component
import java.util.UUID

@Component
class EnvironmentDiffJob(
    applicationContext: ApplicationContext,
    repository: EnvironmentsRepository,
    val service: EnvironmentService,
) : BaseResourceGroupDiffJob<EnvironmentEntity, EnvironmentId, EnvironmentName, EnvironmentResourceId>(
        applicationContext,
        repository,
        EnvironmentDiffJob::class,
    ) {
    override fun createResourceGroup(entity: EnvironmentEntity) = ResourceGroup()

    override fun parentEntity(entity: EnvironmentEntity) = null

    override fun afterFirstDiff(entity: EnvironmentEntity) {
    }

    override fun entityId(uuid: UUID) = EnvironmentId(uuid)

    override fun onStatusChange(
        entity: EnvironmentEntity,
        oldStatus: EntityStatus,
        newStatus: EntityStatus,
        jobData: JobDataMap,
    ) {
        // jobManager.scheduleOneShot(entity, TenantApplyJob::class.java)
    }

    override fun onDiff(
        entity: EnvironmentEntity,
        currentStatus: EntityStatus,
    ) {
        // jobManager.scheduleOneShot(entity, TenantApplyJob::class.java)
    }
}
