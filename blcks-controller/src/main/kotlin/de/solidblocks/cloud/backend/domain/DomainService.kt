package de.solidblocks.cloud.backend.domain

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.ErrorMessage
import de.solidblocks.base.SolidblocksBaseConfiguration
import de.solidblocks.base.SolidblocksDomainsConfiguration
import de.solidblocks.base.entities.DomainId
import de.solidblocks.base.entities.DomainName
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.TenantId
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.controller.jobs.JobManager
import de.solidblocks.cloud.controller.utils.ValidationErrorsException
import de.solidblocks.cloud.controller.utils.throwIfInvalid
import de.solidblocks.cloud.controller.utils.validateDomainName
import de.solidblocks.cloud.model.Page
import de.solidblocks.cloud.model.domains.DomainDeleteResult
import de.solidblocks.cloud.model.domains.DomainEntity
import de.solidblocks.cloud.model.domains.DomainsRepository
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.core.tenant.TenantDeletionStages
import de.solidblocks.core.tenant.TenantDeletionStep
import de.solidblocks.core.tenant.TenantDeletionTarget
import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.annotation.PostConstruct
import org.springframework.dao.DuplicateKeyException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class DomainService(
    private val repository: DomainsRepository,
    private val jobManager: JobManager,
    private val activityLogService: ActivityLogService,
    private val domainsConfiguration: SolidblocksDomainsConfiguration,
    private val baseConfiguration: SolidblocksBaseConfiguration,
) : TenantDeletionStep {
    private val logger = KotlinLogging.logger {}

    fun validate(name: String) = validateDomainName(name)

    @Transactional
    fun create(
        tenant: TenantId,
        name: String,
        permissions: ResourcePermissions,
    ): DomainEntity {
        val canonicalName = name.trim().lowercase()

        validate(canonicalName).throwIfInvalid()

        if (baseConfiguration.isPlatformDomain(canonicalName)) {
            nameReserved()
        }

        if (repository.isVerifiedElsewhere(DomainName(canonicalName), tenant)) {
            nameTaken()
        }

        return (repository.create(tenant, canonicalName, permissions) ?: nameRegistered())
            .also {
                activityLogService.log(
                    it,
                    ActivityLogSeverity.info,
                    "${it.logText()} created",
                )
            }.also { createJobs(it) }
    }

    fun verify(
        id: DomainId,
        permissions: ResourcePermissions,
        hasRecord: (name: String, value: String) -> Boolean,
    ): DomainEntity? {
        val domain = repository.get(id, permissions) ?: return null
        if (domain.isVerified) return domain

        if (!hasRecord(DomainVerification.recordName(domain), DomainVerification.recordValue(domain))) {
            logger.info { "${domain.logText()} has no verification record yet" }
            return domain
        }

        return markVerified(domain, permissions, "verified")
    }

    fun verifyAsAdmin(
        id: DomainId,
        permissions: ResourcePermissions,
    ): DomainEntity? {
        val domain = repository.get(id, permissions) ?: return null
        if (domain.isVerified) return domain

        return markVerified(domain, permissions, "verified by the platform admin")
    }

    private fun markVerified(
        domain: DomainEntity,
        permissions: ResourcePermissions,
        what: String,
    ): DomainEntity {
        if (repository.isVerifiedElsewhere(domain.name, domain.tenant.id)) {
            nameTaken()
        }

        val verified =
            try {
                repository.verify(domain.id, permissions)
            } catch (e: DuplicateKeyException) {
                nameTaken()
            } ?: return domain

        activityLogService.log(verified, ActivityLogSeverity.info, "${verified.logText()} $what")
        return verified
    }

    private fun nameTaken(): Nothing =
        throw ValidationErrorsException(
            listOf(ErrorMessage(ErrorCodes.NAME_TAKEN, "name", "this domain is verified for another account")),
        )

    private fun nameRegistered(): Nothing =
        throw ValidationErrorsException(
            listOf(ErrorMessage(ErrorCodes.NAME_TAKEN, "name", "this domain is already registered for this account")),
        )

    private fun nameReserved(): Nothing =
        throw ValidationErrorsException(
            listOf(
                ErrorMessage(
                    ErrorCodes.NAME_RESERVED,
                    "name",
                    "names below '${baseConfiguration.rootDomain}' belong to the platform and cannot be registered",
                ),
            ),
        )

    @PostConstruct
    fun createJobs() = jobManager.createJobsForExisting("domain", { repository.list(adminPermissions()) }, ::createJobs)

    private fun createJobs(domain: DomainEntity) {
        logger.info { "creating jobs for ${domain.logText()}" }
        jobManager.createAndScheduleJob(
            domain,
            DomainHealthCheckJob::class.java,
            domainsConfiguration.healthCheckInterval,
        )
        jobManager.createAndScheduleJob(
            domain,
            DomainDiffJob::class.java,
            domainsConfiguration.diffCheckInterval,
        )
    }

    fun list(
        tenant: TenantId,
        permissions: ResourcePermissions,
    ): List<DomainEntity> = repository.list(tenant, permissions)

    fun page(
        tenant: TenantId,
        permissions: ResourcePermissions,
        page: Int,
        pageSize: Int,
    ): Page<DomainEntity> = repository.page(tenant, permissions, page, pageSize)

    fun get(
        id: DomainId,
        permissions: ResourcePermissions,
    ): DomainEntity? = repository.get(id, permissions)

    fun listForService(
        service: ServiceId,
        permissions: ResourcePermissions,
    ): List<DomainEntity> = repository.list(service, permissions)

    fun listAssigned(permissions: ResourcePermissions): List<DomainEntity> = repository.listAssigned(permissions)

    @Transactional
    fun assign(
        id: DomainId,
        service: ServiceId,
        environment: EnvironmentId,
        permissions: ResourcePermissions,
    ): DomainEntity? = repository.assign(id, service, environment, permissions)

    @Transactional
    fun delete(
        id: DomainId,
        permissions: ResourcePermissions,
    ): Boolean {
        val domain = repository.get(id, permissions) ?: return false

        activityLogService.log(domain, ActivityLogSeverity.warning, "${domain.logText()} deleted")

        when (val result = repository.delete(id, permissions)) {
            DomainDeleteResult.NotFound -> return false
            is DomainDeleteResult.Assigned ->
                refuse(
                    ErrorCodes.DOMAIN_IN_USE,
                    "${domain.logText()} cannot be deleted because service " +
                        "'${result.assignment.service.name.name}' serves it in environment " +
                        "'${result.assignment.environment.name.name}'",
                )
            DomainDeleteResult.Deleted -> {}
        }

        if (!jobManager.stopAndDeleteAllJobsForEntity(domain)) {
            logger.warn { "a job of ${domain.logText()} outlived the stop, it removes itself on its next run" }
        }

        return true
    }

    private fun refuse(
        code: ErrorCodes,
        message: String,
    ): Nothing = throw ValidationErrorsException(listOf(ErrorMessage(code, "", message)))

    override val what = "domains"

    override val stage = TenantDeletionStages.DOMAINS

    override fun requestDeletion(tenant: TenantDeletionTarget): Int =
        repository.list(tenant.id, adminPermissions()).count { domain ->
            runCatching { delete(domain.id, adminPermissions()) }
                .onFailure { logger.info { "${domain.logText()} not deleted: ${it.message}" } }
                .getOrDefault(false)
        }

    override fun isDeleted(tenant: TenantDeletionTarget) = repository.list(tenant.id, adminPermissions()).isEmpty()

    @Transactional
    fun unassign(
        id: DomainId,
        permissions: ResourcePermissions,
    ): DomainEntity? = repository.unassign(id, permissions)
}
