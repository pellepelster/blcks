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

    /**
     * Creates the domain for [tenant]. A name below the platform's root domain is refused with
     * [ErrorCodes.NAME_RESERVED]: the zone's wildcard record points every such name at the
     * platform, and the proxy routes an assigned domain without asking who the name belongs to,
     * so a tenant could serve its page under another tenant's page or service host. See
     * [SolidblocksBaseConfiguration.isPlatformDomain].
     */
    @Transactional
    fun create(
        tenant: TenantId,
        name: String,
        permissions: ResourcePermissions,
    ): DomainEntity {
        // Domain names are case-insensitive (RFC 1035), store the canonical lowercase form.
        val canonicalName = name.trim().lowercase()

        validate(canonicalName).throwIfInvalid()

        if (baseConfiguration.isPlatformDomain(canonicalName)) {
            nameReserved()
        }

        // Uniqueness is global across all tenants, only meaningful once the input is well-formed.
        // Read first for the message, but the index behind the create is what decides: between this
        // read and the insert another tenant can claim the name, and the repository answers null.
        if (repository.existsAnywhere(DomainName(canonicalName))) {
            nameTaken()
        }

        return (repository.create(tenant, canonicalName, permissions) ?: nameTaken())
            .also {
                activityLogService.log(
                    it,
                    ActivityLogSeverity.info,
                    "${it.logText()} created",
                )
            }.also { createJobs(it) }
    }

    /**
     * The one answer for a name another tenant holds, whether the read above found it or the
     * create lost the race. Nothing of the domain is made on this path: the throw leaves the
     * caller's transaction to roll back, so no activity log and no jobs.
     */
    private fun nameTaken(): Nothing =
        throw ValidationErrorsException(
            listOf(ErrorMessage(ErrorCodes.NAME_TAKEN, "name", "this domain is already registered")),
        )

    /** The answer for a name below the root domain; nothing of the domain is made, as in [nameTaken]. */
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

    /** One page of the tenant's domains, by name. */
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

    /** Every assigned domain across all tenants, in one read; see [DomainsRepository.listAssigned]. */
    fun listAssigned(permissions: ResourcePermissions): List<DomainEntity> = repository.listAssigned(permissions)

    fun listForService(
        service: ServiceId,
        environment: EnvironmentId,
        permissions: ResourcePermissions,
    ): List<DomainEntity> = repository.list(service, environment, permissions)

    /**
     * Serves the domain on [service] in [environment], replacing the assignment it has. Callers own
     * the cross-entity validation; this guards the single-assignment invariant, which the primary
     * key on the domain enforces. The environment need not be deployed, because a domain is
     * assigned before the first deployment.
     */
    @Transactional
    fun assign(
        id: DomainId,
        service: ServiceId,
        environment: EnvironmentId,
        permissions: ResourcePermissions,
    ): DomainEntity? = repository.assign(id, service, environment, permissions)

    /**
     * Deletes the domain and gives its name back, so a mistyped domain is not claimed for every
     * tenant forever. Refuses while a service serves it: the message names that service and the
     * environment it serves it in, because taking the domain off that service is what the reader
     * has to do first.
     *
     * Answers false when the domain is not there, or not visible with [permissions].
     *
     * The activity log entry is written before the row goes. `fk_activity_log_domain` sets the
     * reference to null on the delete, so the line stays readable under the tenant; a refusal
     * rolls the entry back with the rest of the transaction.
     */
    @Transactional
    fun delete(
        id: DomainId,
        permissions: ResourcePermissions,
    ): Boolean {
        val domain = repository.get(id, permissions) ?: return false

        // A deletion starts a loss, so it is a warning and not information.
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

        // Waits for a run in flight: the health check writes for an entity that is now gone. A job
        // that outlives the wait removes itself on its next fire, because its entity is not there.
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

    /**
     * Deletes every domain of the tenant, for the tenant delete. A domain a service still serves
     * is left for the next run of the tenant's destroy job; the services go before the domains,
     * and the delete of a service takes its assignments with it.
     *
     * A domain is deleted for good, not soft-deleted, so this is what the count reports.
     */
    override fun requestDeletion(tenant: TenantDeletionTarget): Int =
        repository.list(tenant.id, adminPermissions()).count { domain ->
            runCatching { delete(domain.id, adminPermissions()) }
                .onFailure { logger.info { "${domain.logText()} not deleted: ${it.message}" } }
                .getOrDefault(false)
        }

    /** Done once no domain of the tenant is left. */
    override fun isDeleted(tenant: TenantDeletionTarget) = repository.list(tenant.id, adminPermissions()).isEmpty()

    /** Takes the domain off the service and environment it was assigned to. */
    @Transactional
    fun unassign(
        id: DomainId,
        permissions: ResourcePermissions,
    ): DomainEntity? = repository.unassign(id, permissions)
}
