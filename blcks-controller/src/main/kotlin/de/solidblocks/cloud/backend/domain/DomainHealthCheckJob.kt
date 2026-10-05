package de.solidblocks.cloud.backend.domain

import de.solidblocks.base.SolidblocksAddressesConfiguration
import de.solidblocks.base.SolidblocksDomainsConfiguration
import de.solidblocks.base.entities.DomainId
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.backend.dns.DnsCheckStatus
import de.solidblocks.cloud.backend.dns.DnsValidator
import de.solidblocks.cloud.controller.jobs.BaseHealthCheckJob
import de.solidblocks.cloud.model.domains.DomainEntity
import de.solidblocks.cloud.model.domains.DomainsRepository
import de.solidblocks.cloud.model.status.ParentStatusReference
import de.solidblocks.cloud.model.status.asStatusParent
import org.quartz.JobDataMap
import org.springframework.context.ApplicationContext
import org.springframework.stereotype.Component
import java.util.UUID

@Component
class DomainHealthCheckJob(
    applicationContext: ApplicationContext,
    repository: DomainsRepository,
    private val dnsValidator: DnsValidator,
    jobConfiguration: SolidblocksDomainsConfiguration,
    private val addressesConfiguration: SolidblocksAddressesConfiguration,
) : BaseHealthCheckJob<DomainEntity, DomainId>(
        applicationContext,
        repository,
        DomainHealthCheckJob::class,
        jobConfiguration,
    ) {
    override fun healthCheck(
        entity: DomainEntity,
        jobData: JobDataMap,
    ): HealthStatus {
        val pointsHere =
            dnsValidator.pointsToOrNull(
                entity.name.name,
                addressesConfiguration.effectiveIpAddressesV4,
                addressesConfiguration.effectiveIpAddressesV6,
            ) ?: return HealthStatus.unknown

        if (!pointsHere) {
            return HealthStatus.unhealthy
        }

        if (!entity.isVerified) {
            return HealthStatus.healthy
        }

        val record =
            dnsValidator.checkTxtOrNull(
                DomainVerification.recordName(entity),
                DomainVerification.recordValue(entity),
            ) ?: return HealthStatus.unknown

        return if (record.status == DnsCheckStatus.OK) HealthStatus.healthy else HealthStatus.unhealthy
    }

    override fun parentEntity(entity: DomainEntity): ParentStatusReference<*> = entity.tenant.asStatusParent()

    override fun entityId(uuid: UUID) = DomainId(uuid)
}
