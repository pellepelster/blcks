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
    // every step of the tenant delete: the families of entities below a tenant, then the systems
    // that store tenant data outside the database. Lazy, because the families are the entity
    // services and one of them reaches back into this one.
    @param:Lazy private val deletionSteps: List<TenantDeletionStep>,
    // reaches back into the service layer, which collects the service managers
    @Lazy private val caddyProxyManager: CaddyProxyManager,
) {
    private val logger = KotlinLogging.logger {}

    companion object {
        /**
         * The prefix blcks keeps for itself. A tenant name becomes a dns label under the root
         * domain and the first segment of bucket and network names, where the hosts and buckets of
         * blcks itself are, so this prefix would let a tenant mint a name that belongs to blcks.
         */
        const val RESERVED_NAME_PREFIX = "blcks"
    }

    fun validate(name: String) = validateName(name)

    /**
     * Whether [name] is still free. It must not start with [RESERVED_NAME_PREFIX], and beyond being
     * unique it must not be another tenant's name cut at a dash, nor have one as its prefix.
     *
     * A page's data lives in a `<tenant name>-<page name>` bucket, so `acme` and `acme-my` can mint
     * one bucket name from two pages and nothing says which owns it (see
     * `PagesService.pageForBucket`). Checked here, where one of the two names does not exist yet.
     *
     * Only names taken from here on are constrained; an older pair stays as it is, and the resolver
     * refuses what it cannot tell apart.
     */
    fun validateAvailability(name: String): List<ErrorMessage> =
        when {
            name.lowercase().startsWith(RESERVED_NAME_PREFIX) ->
                listOf(ErrorMessage(ErrorCodes.NAME_RESERVED, "name", "a name that starts with '$RESERVED_NAME_PREFIX' is not available"))

            repository.list(adminPermissions()).any { it.name.name.sharesBucketNamespaceWith(name) } ->
                listOf(ErrorMessage(ErrorCodes.NAME_TAKEN, "name", "this name is too close to the name of an existing account"))

            else -> emptyList()
        }

    /** Whether either name is the other one cut at a dash, e.g. `acme` and `acme-my`. */
    private fun String.sharesBucketNamespaceWith(other: String) = startsWith("$other-") || other.startsWith("$this-")

    @Transactional
    fun create(
        name: String,
        permissions: ResourcePermissions,
        resourceId: TenantResourceId = TenantResourceId(ModelConstants.newResourceId()),
    ): TenantEntity {
        (validate(name) + validateAvailability(name)).throwIfInvalid()

        val tenant = repository.create(name, permissions, resourceId)
        // "account" and not the glossary's "tenant": the activity log is read by the tenant, and
        // an account is what a tenant is called where a tenant reads it (see doc/GLOSSARY.md).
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

    /**
     * The last step of the tenant delete, once every [TenantDeletionStep] answers
     * [TenantDeletionStep.isDeleted]: the database graph goes in one transaction (see
     * [TenantPurgeRepository]), then the scheduled jobs.
     *
     * Nothing of the tenant is left outside the database by the time this runs; the steps removed
     * it while the rows that find it were still there. `deleted` is recorded first, so a wipe that
     * fails at the purge says the steps are through and only the purge is left.
     */
    private fun wipe(tenant: TenantEntity) {
        if (tenant.deleted == null) {
            repository.markDeleted(tenant.id)
        }

        // The data is gone by now, so a purge that fails leaves a row whose blobs are missing. The
        // delete can simply be retried; the resource id is what finds the row's leftovers if it
        // is not.
        val purge =
            runCatching { purgeRepository.purge(tenant.id) }.getOrElse {
                throw IllegalStateException(
                    "purging ${tenant.logText()} (${tenant.resourceId.id}) failed; its data is already removed, retry the delete",
                    it,
                )
            }
        logger.info { "purged ${tenant.logText()}: ${purge.entityIds.size} entities" }

        purge.entityIds.forEach { jobManager.deleteAllJobsFor(it) }

        // the rows a token is resolved from are gone, so nothing kept for one may answer again
        principalTenants.forget()

        // the tenant's page sites disappear from the proxy
        caddyProxyManager.reconcile()
    }

    /**
     * Records that the delete of the tenant was asked for and answers the row as it is now. Null
     * when [permissions] cannot see it. Asking twice is not an error; the request stands.
     *
     * Nothing is removed here. The diff and health check jobs are stopped, [TenantDestroyJob] takes
     * their place, and that job takes the tenant apart step by step before it wipes it. The
     * stop is best effort, and the job rebuild at start is the backstop.
     */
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

        // "account" and not the glossary's "tenant": the activity log is read by the tenant.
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

    /**
     * One run of the delete of [tenant], for [TenantDestroyJob]: the step that is next in the
     * delete order is asked to start, or the tenant is wiped once every step is done.
     *
     * One step per run. A family of entities hands them to their own destroy jobs, which take
     * minutes, so there is nothing to gain from asking the next step in the same run. A step that
     * could not finish is asked again on the next run, and the steps after it wait for it.
     */
    fun advanceDeletion(tenant: TenantEntity) {
        val steps = deletionSteps.sortedBy { it.stage }
        require(steps.map { it.stage }.distinct().size == steps.size) {
            "two steps share a stage: ${steps.map { "${it.what}=${it.stage}" }}"
        }

        val target = TenantDeletionTarget(tenant.id, tenant.resourceId, tenant.name)

        // A tenant marked deleted is through the steps already; only its purge is left.
        val waiting = if (tenant.deleted == null) steps.firstOrNull { !it.isDeleted(target) } else null

        if (waiting != null) {
            val requested = waiting.requestDeletion(target)
            logger.info { "${tenant.logText()} waits for ${waiting.what}, asked for the delete of $requested" }
            return
        }

        wipe(tenant)
    }

    fun list(permissions: ResourcePermissions): List<TenantEntity> = repository.list(permissions)

    /** One page of the tenants of the installation, by name. */
    fun page(
        permissions: ResourcePermissions,
        page: Int,
        pageSize: Int,
    ): Page<TenantEntity> = repository.page(permissions, filter = null, page = page, pageSize = pageSize)

    @PostConstruct
    fun createJobs() = jobManager.createJobsForExisting("tenant", { repository.list(adminPermissions()) }, ::createJobs)

    private fun createJobs(tenant: TenantEntity) {
        logger.info { "creating jobs for ${tenant.logText()}" }

        // While it is being deleted, a diff would report a tenant that is on its way out as ok.
        // A tenant already marked deleted takes it too: its purge is what is left to retry.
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
