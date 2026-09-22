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

/**
 * A domain is healthy when its DNS points to this controller's ip addresses, and, once it is
 * verified, while its verification TXT record is still published.
 *
 * The record is what proves the tenant controls the name (see [DomainVerification]), so a verified
 * domain that no longer publishes it no longer proves anything. A record that carries another value
 * is no better than none: it proves control no more than an absent one does.
 *
 * Only a verified domain is held to the record. A pending one has not published it yet by
 * definition, and failing it for that would make every new domain unhealthy from the moment it is
 * created until the tenant gets round to the record.
 *
 * A lookup that could not be answered at all is [HealthStatus.unknown] rather than a failure,
 * on the addresses as on the record: one resolver hiccup must not report a domain that is set up
 * correctly as broken. A name that does not exist is an answer, not a failure, and is unhealthy.
 *
 * Nothing here writes: `verified` is set once and never cleared (see `DomainService.verify` and the
 * `VERIFIED IS NULL` guard in `DomainsRepository.verify`), so a domain that loses its record goes
 * unhealthy and stays verified. Re-publishing the record makes it healthy again without a second
 * verification.
 */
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
        // first, and on its own: a name that does not point here serves nothing, whatever it
        // publishes, and the txt lookup it saves is one the resolver is not asked for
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

        // A lookup the resolver could not answer says nothing about the record, so it is neither a
        // pass nor a failure: one hiccup must not report a domain that is set up correctly as
        // broken, nor keep a domain that lost its record healthy.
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
