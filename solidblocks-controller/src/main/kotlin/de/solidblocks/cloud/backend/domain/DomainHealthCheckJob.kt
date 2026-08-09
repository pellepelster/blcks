package de.solidblocks.cloud.backend.domain

import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.backend.jobs.BaseHealthCheckJob
import de.solidblocks.cloud.model.domains.DomainEntity
import de.solidblocks.cloud.model.domains.DomainsRepository
import de.solidblocks.cloud.model.entities.DomainId
import de.solidblocks.cloud.model.entities.logText
import org.quartz.JobDataMap
import org.springframework.context.ApplicationContext
import org.springframework.stereotype.Component
import java.util.UUID

@Component
class DomainHealthCheckJob(
    applicationContext: ApplicationContext,
    repository: DomainsRepository,
) : BaseHealthCheckJob<DomainEntity, DomainId>(
        applicationContext,
        repository,
        DomainHealthCheckJob::class,
    ) {
    override fun healthCheck(
        entity: DomainEntity,
        jobData: JobDataMap,
    ): HealthStatus = HealthStatus.healthy

    override fun parentEntity(entity: DomainEntity) = null

    override fun onHealthy(entity: DomainEntity) {
        logger.info { "${entity.logText()} changed to healthy" }
    }

    override fun entityId(uuid: UUID) = DomainId(uuid)
}
