package de.solidblocks.cloud.backend.tenant

import de.solidblocks.base.SolidblocksBaseConfiguration
import de.solidblocks.base.throwIfHasErrors
import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.backend.jobs.JobManager
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.backend.resourcegroup.ResourceGroupService
import de.solidblocks.cloud.backend.validation.validateName
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.ModelConstants.DEFAULT_RESOURCE_GROUP_NAME
import de.solidblocks.cloud.model.entities.TenantName
import de.solidblocks.cloud.model.entities.logText
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.tenants.TenantEntity
import de.solidblocks.cloud.model.tenants.TenantsRepository
import de.solidblocks.core.utils.isOpenApiProfile
import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.annotation.PostConstruct
import org.springframework.core.env.Environment
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class TenantsService(
    private val repository: TenantsRepository,
    private val activityLogService: ActivityLogService,
    private val jobManager: JobManager,
    private val baseConfiguration: SolidblocksBaseConfiguration,
    private val environment: Environment,
    private val resourceGroupService: ResourceGroupService,
    private val environmentService: EnvironmentService,
) {
    private val logger = KotlinLogging.logger {}

    fun validate(name: String) = validateName(name)

    @Transactional
    fun create(
        name: String,
        permissions: ResourcePermissions,
    ): TenantEntity {
        validate(name).throwIfHasErrors()

        val tenant = repository.create(name, permissions)
        activityLogService.log(tenant, ActivityLogSeverity.info, "tenant '${tenant.name.name}' created")
        createJobs(tenant)

        resourceGroupService.create(tenant.id, DEFAULT_RESOURCE_GROUP_NAME, adminPermissions())
        environmentService.create(
            tenant = tenant.id,
            name = ModelConstants.DEFAULT_ENVIRONMENT_NAME,
            publicDefault = true,
            permissions = adminPermissions(),
        )

        return repository.get(tenant.id, adminPermissions())!!
    }

    fun getByName(
        name: TenantName,
        permissions: ResourcePermissions,
    ): TenantEntity? = repository.get(name, permissions)

    fun list(permissions: ResourcePermissions): List<TenantEntity> = repository.list(permissions)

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
        jobManager.createAndScheduleDiffJob(tenant, TenantDiffJob::class.java)

        jobManager.createAndScheduleJob(
            tenant,
            TenantHealthCheckJob::class.java,
            baseConfiguration.healthCheckInterval,
        )
    }
}
