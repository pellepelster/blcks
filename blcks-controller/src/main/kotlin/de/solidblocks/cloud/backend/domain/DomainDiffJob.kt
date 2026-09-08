package de.solidblocks.cloud.backend.domain

import de.solidblocks.base.entities.DomainId
import de.solidblocks.cloud.controller.jobs.BaseEntityStatusJob
import de.solidblocks.cloud.model.domains.DomainEntity
import de.solidblocks.cloud.model.domains.DomainStatus
import de.solidblocks.cloud.model.domains.DomainsRepository
import de.solidblocks.cloud.model.status.ParentStatusReference
import org.quartz.JobDataMap
import org.springframework.context.ApplicationContext
import org.springframework.stereotype.Component
import java.util.UUID

/**
 * Status job for domains, reporting [DomainStatus.ok] unconditionally.
 *
 * A domain owns no provisioned infrastructure, and whether its dns points here is
 * [DomainHealthCheckJob]'s question. Without a status job it would stay `unknown`, which the
 * console reads as broken.
 *
 * Runs on every status, so it also recovers an entity from `error`.
 */
@Component
class DomainDiffJob(
    applicationContext: ApplicationContext,
    repository: DomainsRepository,
) : BaseEntityStatusJob<DomainEntity, DomainId, DomainStatus>(
        applicationContext,
        repository,
        DomainDiffJob::class,
        DomainStatus.error,
    ) {
    override fun entityStatus(
        entity: DomainEntity,
        currentStatus: DomainStatus?,
        jobData: JobDataMap,
    ) = DomainStatus.ok

    override fun parentEntity(entity: DomainEntity): ParentStatusReference<*>? = null

    override fun entityId(uuid: UUID) = DomainId(uuid)
}
