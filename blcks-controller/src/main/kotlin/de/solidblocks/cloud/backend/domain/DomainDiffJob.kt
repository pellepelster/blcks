package de.solidblocks.cloud.backend.domain

import de.solidblocks.cloud.backend.jobs.BaseEntityStatusJob
import de.solidblocks.cloud.model.domains.DomainEntity
import de.solidblocks.cloud.model.domains.DomainsRepository
import de.solidblocks.cloud.model.entities.DomainId
import de.solidblocks.cloud.model.status.EntityStatus
import org.quartz.JobDataMap
import org.springframework.context.ApplicationContext
import org.springframework.stereotype.Component
import java.util.UUID

@Component
class DomainDiffJob(
    applicationContext: ApplicationContext,
    repository: DomainsRepository,
) : BaseEntityStatusJob<DomainEntity, DomainId>(
        applicationContext,
        repository,
        DomainDiffJob::class,
        EntityStatus.entries.toSet(),
    ) {
    override fun entityStatus(
        entity: DomainEntity,
        jobData: JobDataMap,
    ) = EntityStatus.ok

    override fun parentEntity(entity: DomainEntity) = null

    override fun entityId(uuid: UUID) = DomainId(uuid)
}
