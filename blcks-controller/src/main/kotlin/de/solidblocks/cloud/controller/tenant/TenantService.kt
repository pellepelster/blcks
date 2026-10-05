package de.solidblocks.cloud.controller.tenant

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.ErrorMessage
import de.solidblocks.base.SolidblocksTenantsConfiguration
import de.solidblocks.base.entities.TenantName
import de.solidblocks.base.entities.TenantResourceId
import de.solidblocks.cloud.backend.caddy.CaddyProxyManager
import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.backend.resourcegroup.ResourceGroupService
import de.solidblocks.cloud.backend.user.PrincipalTenantCache
import de.solidblocks.cloud.controller.jobs.JobManager
import de.solidblocks.cloud.controller.utils.throwIfInvalid
import de.solidblocks.cloud.controller.utils.validateName
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.ModelConstants.DEFAULT_RESOURCE_GROUP_NAME
import de.solidblocks.cloud.model.Page
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.tenants.TenantDeletionResult
import de.solidblocks.cloud.model.tenants.TenantEntity
import de.solidblocks.cloud.model.tenants.TenantPurgeRepository
import de.solidblocks.cloud.model.tenants.TenantsRepository
import de.solidblocks.core.tenant.TenantDeletionStep
import de.solidblocks.core.tenant.TenantDeletionTarget
import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.annotation.PostConstruct
import org.springframework.context.annotation.Lazy
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class TenantService(
    private val repository: TenantsRepository,
    private val activityLogService: ActivityLogService,
    private val jobManager: JobManager,
    private val tenantsConfiguration: SolidblocksTenantsConfiguration,
    private val resourceGroupService: ResourceGroupService,
    private val environmentService: EnvironmentService,
    private val purgeRepository: TenantPurgeRepository,
    private val principalTenants: PrincipalTenantCache,
    @param:Lazy private val deletionSteps: List<TenantDeletionStep>,
    @Lazy private val caddyProxyManager: CaddyProxyManager,
) {
    private val logger = KotlinLogging.logger {}

    companion object {
        const val RESERVED_NAME_PREFIX = "blcks"
    }

    fun validate(name: String) = validateName(name)

    fun validateAvailability(name: String): List<ErrorMessage> =
        when {
            name.lowercase().startsWith(RESERVED_NAME_PREFIX) ->
                listOf(ErrorMessage(ErrorCodes.NAME_RESERVED, "name", "a name that starts with '$RESERVED_NAME_PREFIX' is not available"))

            repository.list(adminPermissions()).any { it.name.name.sharesBucketNamespaceWith(name) } ->
                listOf(ErrorMessage(ErrorCodes.NAME_TAKEN, "name", "this name is too close to the name of an existing account"))

            else -> emptyList()
        }

    private fun String.sharesBucketNamespaceWith(other: String) = startsWith("$other-") || other.startsWith("$this-")

    @Transactional
    fun create(
        name: String,
        permissions: ResourcePermissions,
        resourceId: TenantResourceId = TenantResourceId(ModelConstants.newResourceId()),
    ): TenantEntity {
        (validate(name) + validateAvailability(name)).throwIfInvalid()

        val tenant = repository.create(name, permissions, resourceId)
        activityLogService.log(tenant, ActivityLogSeverity.info, "account '${tenant.name.name}' created")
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

    private fun wipe(tenant: TenantEntity) {
        if (tenant.deleted == null) {
            repository.markDeleted(tenant.id)
        }

        val purge =
            runCatching { purgeRepository.purge(tenant.id) }.getOrElse {
                throw IllegalStateException(
                    "purging ${tenant.logText()} (${tenant.resourceId.id}) failed; its data is already removed, retry the delete",
                    it,
                )
            }
        logger.info { "purged ${tenant.logText()}: ${purge.entityIds.size} entities" }

        purge.entityIds.forEach { jobManager.deleteAllJobsFor(it) }

        principalTenants.forget()

        caddyProxyManager.reconcile()
    }

    fun requestDeletion(
        name: TenantName,
        permissions: ResourcePermissions,
    ): TenantEntity? {
        val tenant = repository.get(name, permissions) ?: return null

        when (repository.requestDeletion(tenant.id, permissions)) {
            TenantDeletionResult.NotFound -> return null
            TenantDeletionResult.NotActive ->
                throw IllegalStateException("${tenant.logText()} is already wiped, only its purge is left")
            TenantDeletionResult.AlreadyRequested -> return tenant
            TenantDeletionResult.Requested -> {}
        }

        activityLogService.log(
            tenant,
            ActivityLogSeverity.warning,
            "delete requested for account '${tenant.name.name}'",
        )

        if (!jobManager.stopAndDeleteAllJobsForEntity(tenant)) {
            logger.warn { "a job of ${tenant.logText()} outlived the stop, it removes itself on its next run" }
        }
        jobManager.createAndScheduleJobNow(tenant, TenantDestroyJob::class.java, tenantsConfiguration.diffCheckInterval)

        return repository.get(tenant.id, permissions)
    }

    fun advanceDeletion(tenant: TenantEntity) {
        val steps = deletionSteps.sortedBy { it.stage }
        require(steps.map { it.stage }.distinct().size == steps.size) {
            "two steps share a stage: ${steps.map { "${it.what}=${it.stage}" }}"
        }

        val target = TenantDeletionTarget(tenant.id, tenant.resourceId, tenant.name)

        val waiting = if (tenant.deleted == null) steps.firstOrNull { !it.isDeleted(target) } else null

        if (waiting != null) {
            val requested = waiting.requestDeletion(target)
            logger.info { "${tenant.logText()} waits for ${waiting.what}, asked for the delete of $requested" }
            return
        }

        wipe(tenant)
    }

    fun list(permissions: ResourcePermissions): List<TenantEntity> = repository.list(permissions)

    fun page(
        permissions: ResourcePermissions,
        page: Int,
        pageSize: Int,
    ): Page<TenantEntity> = repository.page(permissions, filter = null, page = page, pageSize = pageSize)

    @PostConstruct
    fun createJobs() = jobManager.createJobsForExisting("tenant", { repository.list(adminPermissions()) }, ::createJobs)

    private fun createJobs(tenant: TenantEntity) {
        logger.info { "creating jobs for ${tenant.logText()}" }

        if (tenant.deletionRequested != null) {
            jobManager.createAndScheduleJob(tenant, TenantDestroyJob::class.java, tenantsConfiguration.diffCheckInterval)
            return
        }

        jobManager.createAndScheduleJob(
            tenant,
            TenantDiffJob::class.java,
            tenantsConfiguration.diffCheckInterval,
        )

        jobManager.createAndScheduleJob(
            tenant,
            TenantHealthCheckJob::class.java,
            tenantsConfiguration.healthCheckInterval,
        )
    }
}
