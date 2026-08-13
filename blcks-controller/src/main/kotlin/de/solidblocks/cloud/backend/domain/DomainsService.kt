package de.solidblocks.cloud.backend.domain

import de.solidblocks.base.ErrorMessage
import de.solidblocks.base.SolidblocksBaseConfiguration
import de.solidblocks.cloud.backend.error.ValidationErrorsException
import de.solidblocks.cloud.backend.jobs.JobManager
import de.solidblocks.cloud.backend.validation.validateDomainName
import de.solidblocks.cloud.model.domains.DomainEntity
import de.solidblocks.cloud.model.domains.DomainsRepository
import de.solidblocks.cloud.model.entities.DomainId
import de.solidblocks.cloud.model.entities.DomainName
import de.solidblocks.cloud.model.entities.ServiceId
import de.solidblocks.cloud.model.entities.TenantId
import de.solidblocks.cloud.model.entities.logText
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.core.utils.isOpenApiProfile
import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.annotation.PostConstruct
import org.springframework.core.env.Environment
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/** Owns the `Domain` entity; the only code that talks to [DomainsRepository]. */
@Service
class DomainsService(
    private val repository: DomainsRepository,
    private val jobManager: JobManager,
    private val baseConfiguration: SolidblocksBaseConfiguration,
    private val environment: Environment,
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

        val formatErrors = validate(canonicalName)
        if (formatErrors.isNotEmpty()) {
            throw ValidationErrorsException(formatErrors)
        }

        // Uniqueness is global across all tenants, only meaningful once the input is well-formed.
        if (repository.existsAnywhere(DomainName(canonicalName))) {
            throw ValidationErrorsException(
                listOf(ErrorMessage("NAME_TAKEN", "name", "this domain is already registered")),
            )
        }

        return repository.create(tenant, canonicalName, permissions).also { createJobs(it) }
    }

    @PostConstruct
    fun createJobs() {
        if (environment.isOpenApiProfile()) {
            return
        }

        logger.info { "creating domain jobs" }
        repository.list(adminPermissions()).forEach {
            createJobs(it)
        }
    }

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

    /** The domains connected to [service]. */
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
