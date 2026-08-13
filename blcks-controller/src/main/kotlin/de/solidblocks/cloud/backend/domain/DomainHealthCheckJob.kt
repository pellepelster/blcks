package de.solidblocks.cloud.backend.domain

import de.solidblocks.base.SolidblocksBaseConfiguration
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.backend.dns.DnsValidator
import de.solidblocks.cloud.backend.jobs.BaseHealthCheckJob
import de.solidblocks.cloud.model.domains.DomainEntity
import de.solidblocks.cloud.model.domains.DomainsRepository
import de.solidblocks.cloud.model.entities.DomainId
import de.solidblocks.cloud.model.entities.logText
import de.solidblocks.cloud.model.status.ParentStatusReference
import org.quartz.JobDataMap
import org.springframework.context.ApplicationContext
import org.springframework.stereotype.Component
import java.util.UUID

/** A domain is healthy when its DNS points to this controller's ip addresses. */
@Component
class DomainHealthCheckJob(
    applicationContext: ApplicationContext,
    repository: DomainsRepository,
    private val dnsValidator: DnsValidator,
    private val baseConfiguration: SolidblocksBaseConfiguration,
) : BaseHealthCheckJob<DomainEntity, DomainId>(
        applicationContext,
        repository,
        DomainHealthCheckJob::class,
    ) {
    override fun healthCheck(
        entity: DomainEntity,
        jobData: JobDataMap,
    ): HealthStatus =
        if (dnsValidator.pointsTo(
                entity.name.name,
                baseConfiguration.effectiveIpAddressesV4,
                baseConfiguration.effectiveIpAddressesV6,
            )
        ) {
            HealthStatus.healthy
        } else {
            HealthStatus.unhealthy
        }

    override fun parentEntity(entity: DomainEntity): ParentStatusReference<*>? = null

    override fun onHealthy(entity: DomainEntity) {
        logger.info { "${entity.logText()} changed to healthy" }
    }

    override fun entityId(uuid: UUID) = DomainId(uuid)
}
