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

/**
 * Takes a tenant whose delete was asked for apart and then wipes it.
 * [TenantService.requestDeletion] schedules it in place of the diff and health check jobs, and a
 * restart schedules it again for every tenant with a delete request.
 *
 * One family of entities per run, in delete order (see
 * [de.solidblocks.core.tenant.TenantDeletionStages]), and the run only asks: the entity destroy
 * jobs do the work, and this job comes back on its interval to see whether the family is through.
 * The wipe follows once every family is, and the row it removes is what retires this job:
 * [BaseEntityJob.execute] deletes a job whose entity is gone.
 *
 * It reports no status of its own. A tenant provisions nothing, so there is nothing to diff and
 * nothing to report; what the delete does is in the activity log of the entities it removes.
 */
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

    /**
     * Retired by nothing the row says, unlike every other destroy job. `deleted` on a tenant means
     * the wipe removed its data and left the rows, so the run that reads it is the one that has the
     * purge left to do. What retires this job is the purge taking the row: [BaseEntityJob.execute]
     * deletes a job whose entity is gone.
     */
    override fun isRetired(entity: TenantEntity) = false

    /**
     * Stands aside for a tenant nobody asked to delete. The job is only made for one that was
     * asked for, so this is the case where the request was withdrawn by hand.
     */
    override fun skip(entity: TenantEntity) = if (entity.deletionRequested == null) "no delete was requested" else null

    override fun parentEntity(entity: TenantEntity): ParentStatusReference<*>? = null

    override fun entityId(uuid: UUID) = TenantId(uuid)
}
