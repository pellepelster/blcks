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
