package de.solidblocks.cloud.controller.tenant

import de.solidblocks.base.entities.TenantId
import de.solidblocks.cloud.controller.jobs.BaseEntityJob
import de.solidblocks.cloud.model.status.ParentStatusReference
import de.solidblocks.cloud.model.tenants.TenantEntity
import de.solidblocks.cloud.model.tenants.TenantsRepository
import org.quartz.JobDataMap
import org.springframework.context.ApplicationContext
import org.springframework.stereotype.Component
import java.util.UUID

@Component
class TenantDestroyJob(
    applicationContext: ApplicationContext,
    repository: TenantsRepository,
    private val service: TenantService,
) : BaseEntityJob<TenantEntity, TenantId>(applicationContext, repository, TenantDestroyJob::class) {
    override fun executeForEntity(
        entity: TenantEntity,
        jobData: JobDataMap,
    ): Boolean {
        service.advanceDeletion(entity)
        return true
    }

    override fun isDone(entity: TenantEntity) = entity.deletionRequested == null

    override fun parentEntity(entity: TenantEntity): ParentStatusReference<*>? = null

    override fun entityId(uuid: UUID) = TenantId(uuid)
}
