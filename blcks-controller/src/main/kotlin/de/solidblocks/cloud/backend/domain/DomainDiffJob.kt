package de.solidblocks.cloud.backend.domain

import de.solidblocks.base.entities.DomainId
import de.solidblocks.cloud.backend.dns.DnsCheckStatus
import de.solidblocks.cloud.backend.dns.DnsValidator
import de.solidblocks.cloud.controller.jobs.BaseEntityStatusJob
import de.solidblocks.cloud.controller.utils.ValidationErrorsException
import de.solidblocks.cloud.model.domains.DomainEntity
import de.solidblocks.cloud.model.domains.DomainStatus
import de.solidblocks.cloud.model.domains.DomainsRepository
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.status.ParentStatusReference
import org.quartz.JobDataMap
import org.springframework.context.ApplicationContext
import org.springframework.stereotype.Component
import java.util.UUID

/**
 * Reconciles a domain with its verification record: the status says where the record stands, and a
 * domain whose record is there is marked verified.
 *
 * Verification used to happen only when a tenant pressed Verify in the console. A tenant who
 * published the record afterwards and did not come back stayed pending for good, although the
 * proof was there for anyone to read. The button stays, because it answers at once; this is what
 * makes it unnecessary.
 *
 * A verified domain is answered [DomainStatus.idle] without a lookup. Verification is a latch - see
 * `DomainService.verify` and the `VERIFIED IS NULL` guard in `DomainsRepository.verify` - so there
 * is nothing left to reconcile, and a name that is already proved should not cost a dns query every
 * few seconds. Nothing here clears `verified`; whether a verified domain still publishes its record
 * is [DomainHealthCheckJob]'s question, and it answers it with the domain's health.
 *
 * A lookup the resolver could not answer leaves the status as it is. Reading it as a missing record
 * would report a domain that is set up correctly as broken, and would write an activity log entry
 * for every hiccup.
 */
@Component
class DomainDiffJob(
    applicationContext: ApplicationContext,
    repository: DomainsRepository,
    private val domainService: DomainService,
    private val dnsValidator: DnsValidator,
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
    ): DomainStatus {
        if (entity.isVerified) {
            return DomainStatus.idle
        }

        val record =
            dnsValidator.checkTxtOrNull(
                DomainVerification.recordName(entity),
                DomainVerification.recordValue(entity),
            ) ?: return currentStatus ?: DomainStatus.unknown

        return when (record.status) {
            DnsCheckStatus.OK -> verify(entity)
            DnsCheckStatus.MISSING -> DomainStatus.missing
            DnsCheckStatus.MISMATCH -> DomainStatus.mismatch
        }
    }

    /**
     * Marks [entity] verified, which writes the activity log entry a tenant reads.
     *
     * The record was just read, so `verify` is handed that answer rather than asked to look it up a
     * second time.
     *
     * A name another tenant holds verified is refused, and nothing this job does will change that:
     * reported as [DomainStatus.error] rather than thrown, because a job has no caller to refuse
     * and a thrown refusal would mark the run failed every time it fires.
     */
    private fun verify(entity: DomainEntity): DomainStatus =
        try {
            val verified = domainService.verify(entity.id, adminPermissions()) { _, _ -> true }
            if (verified?.isVerified == true) DomainStatus.idle else DomainStatus.missing
        } catch (e: ValidationErrorsException) {
            logger.info { "${entity.logText()} could not be verified: ${e.errors.joinToString { it.message }}" }
            DomainStatus.error
        }

    override fun parentEntity(entity: DomainEntity): ParentStatusReference<*>? = null

    override fun entityId(uuid: UUID) = DomainId(uuid)
}
