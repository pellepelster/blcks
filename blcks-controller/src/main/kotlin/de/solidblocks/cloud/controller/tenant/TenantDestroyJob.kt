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
 * The wipe follows once every family is, and the row it removes is what ends this job:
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
     * Done only once the request is withdrawn. The job is made for a tenant whose delete was
     * asked for, so a row without [TenantEntity.deletionRequested] is one where it was withdrawn
     * by hand, and there is
     * nothing left for this job to advance; a new request schedules it again
     * ([TenantService.requestDeletion]).
     *
     * Not by `deleted`, unlike every other destroy job: on a tenant it means the wipe removed the
     * data and left the rows, so the run that reads it is the one that has the purge left to do.
     * Past that, what ends this job is the purge taking the row: [BaseEntityJob.execute]
     * deletes a job whose entity is gone.
     */
    override fun isDone(entity: TenantEntity) = entity.deletionRequested == null

    override fun parentEntity(entity: TenantEntity): ParentStatusReference<*>? = null

    override fun entityId(uuid: UUID) = TenantId(uuid)
}
