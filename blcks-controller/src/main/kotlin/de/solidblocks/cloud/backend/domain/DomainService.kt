package de.solidblocks.cloud.backend.domain

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.ErrorMessage
import de.solidblocks.base.SolidblocksBaseConfiguration
import de.solidblocks.base.entities.DomainId
import de.solidblocks.base.entities.DomainName
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.TenantId
import de.solidblocks.base.entities.logText
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.controller.jobs.JobManager
import de.solidblocks.cloud.controller.utils.ValidationErrorsException
import de.solidblocks.cloud.controller.utils.throwIfInvalid
import de.solidblocks.cloud.controller.utils.validateDomainName
import de.solidblocks.cloud.model.domains.DomainEntity
import de.solidblocks.cloud.model.domains.DomainsRepository
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.annotation.PostConstruct
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class DomainService(
    private val repository: DomainsRepository,
    private val jobManager: JobManager,
    private val activityLogService: ActivityLogService,
    private val baseConfiguration: SolidblocksBaseConfiguration,
) {
    private val logger = KotlinLogging.logger {}

    fun validate(name: String) = validateDomainName(name)

    @Transactional
    fun create(
        tenant: TenantId,
        name: String,
        permissions: ResourcePermissions,
    ): DomainEntity {
        // Domain names are case-insensitive (RFC 1035), store the canonical lowercase form.
        val canonicalName = name.trim().lowercase()

        validate(canonicalName).throwIfInvalid()

        // Uniqueness is global across all tenants, only meaningful once the input is well-formed.
        if (repository.existsAnywhere(DomainName(canonicalName))) {
            throw ValidationErrorsException(
                listOf(ErrorMessage(ErrorCodes.NAME_TAKEN, "name", "this domain is already registered")),
            )
        }

        return repository
            .create(tenant, canonicalName, permissions)
            .also {
                activityLogService.log(
                    it,
                    ActivityLogSeverity.info,
                    "domain '${it.name.name}' (${it.resourceId.id}) created",
                )
            }.also { createJobs(it) }
    }

    @PostConstruct
    fun createJobs() = jobManager.createJobsForExisting("domain", { repository.list(adminPermissions()) }, ::createJobs)

    private fun createJobs(domain: DomainEntity) {
        logger.info { "creating jobs for ${domain.logText()}" }
        jobManager.createAndScheduleJob(
            domain,
            DomainHealthCheckJob::class.java,
            baseConfiguration.healthCheckInterval,
        )
        jobManager.createAndScheduleJob(
            domain,
            DomainDiffJob::class.java,
            baseConfiguration.diffCheckInterval,
        )
    }

    fun list(
        tenant: TenantId,
        permissions: ResourcePermissions,
    ): List<DomainEntity> = repository.list(tenant, permissions)

    fun get(
        id: DomainId,
        permissions: ResourcePermissions,
    ): DomainEntity? = repository.get(id, permissions)

    fun listForService(
        service: ServiceId,
        permissions: ResourcePermissions,
    ): List<DomainEntity> = repository.list(service, permissions)

    /**
     * Points the domain at [service], or disconnects it when null. Callers own the
     * cross-entity validation (the service exists, the domain is free to connect);
     * this only guards the single-service invariant, which the model's one
     * `service` column enforces by construction.
     */
    @Transactional
    fun assignService(
        id: DomainId,
        service: ServiceId?,
        permissions: ResourcePermissions,
    ): DomainEntity? = repository.assignService(id, service, permissions)
}
