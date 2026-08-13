package de.solidblocks.cloud.backend.domain

import de.solidblocks.cloud.backend.jobs.BaseEntityStatusJob
import de.solidblocks.cloud.model.domains.DomainEntity
import de.solidblocks.cloud.model.domains.DomainStatus
import de.solidblocks.cloud.model.domains.DomainsRepository
import de.solidblocks.cloud.model.entities.DomainId
import de.solidblocks.cloud.model.status.ParentStatusReference
import org.quartz.JobDataMap
import org.springframework.context.ApplicationContext
import org.springframework.stereotype.Component
import java.util.UUID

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
        jobData: JobDataMap,
    ) = DomainStatus.ok

    override fun parentEntity(entity: DomainEntity): ParentStatusReference<*>? = null

    override fun entityId(uuid: UUID) = DomainId(uuid)
}
