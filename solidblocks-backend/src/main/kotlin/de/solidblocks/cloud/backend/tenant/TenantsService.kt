package de.solidblocks.cloud.backend.tenant

import de.solidblocks.base.SolidblocksBaseConfiguration
import de.solidblocks.cloud.backend.error.ErrorMessage
import de.solidblocks.cloud.backend.jobs.JobManager
import de.solidblocks.cloud.backend.jobs.TenantHealthCheckJob
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.backend.utils.isOpenApiProfile
import de.solidblocks.cloud.backend.validation.nameErrors
import de.solidblocks.cloud.backend.validation.requireValidName
import de.solidblocks.cloud.model.entities.TenantName
import de.solidblocks.cloud.model.entities.logText
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.tenants.TenantEntity
import de.solidblocks.cloud.model.tenants.TenantsRepository
import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.annotation.PostConstruct
import org.springframework.core.env.Environment
import org.springframework.stereotype.Service

/** Owns the `Tenant` entity; the only code that talks to [TenantsRepository]. */
@Service
class TenantsService(
    private val repository: TenantsRepository,
    private val activityLogService: ActivityLogService,
    private val jobManager: JobManager,
    private val baseConfiguration: SolidblocksBaseConfiguration,
    private val environment: Environment,
) {
    private val logger = KotlinLogging.logger {}

    /** Validates the tenant name with the shared name rules; returns the field errors, if any. */
    fun validateName(name: String): List<ErrorMessage> = nameErrors(name)

    fun create(
        name: String,
        permissions: ResourcePermissions,
    ): TenantEntity {
        // safety net: callers must validate the name first (see validateName)
        requireValidName(name)
        val tenant = repository.create(name, permissions)
        activityLogService.log(tenant, ActivityLogSeverity.info, "tenant '${tenant.name.name}' created")
        createJobs(tenant)
        return tenant
    }

    fun getByName(
        name: TenantName,
        permissions: ResourcePermissions,
    ): TenantEntity? = repository.get(name, permissions)

    @PostConstruct
    fun createJobs() {
        if (environment.isOpenApiProfile()) {
            return
        }

        logger.info { "creating tenant jobs" }
        repository.list(adminPermissions()).forEach {
            createJobs(it)
        }
    }

    private fun createJobs(tenant: TenantEntity) {
        logger.info { "creating jobs for ${tenant.logText()}" }
        // jobManager.scheduleOneShot(tenant, TenantDiffJob::class.java)
        // jobManager.createAndScheduleDiffJob(tenant, TenantDiffJob::class.java)
        jobManager.createAndScheduleJob(
            tenant,
            TenantHealthCheckJob::class.java,
            baseConfiguration.healthCheckInterval,
        )
    }
}
