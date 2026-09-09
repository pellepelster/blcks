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
import de.solidblocks.cloud.controller.jobs.JobManager
import de.solidblocks.cloud.controller.utils.throwIfInvalid
import de.solidblocks.cloud.controller.utils.validateName
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.ModelConstants.DEFAULT_RESOURCE_GROUP_NAME
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.tenants.TenantDeletionResult
import de.solidblocks.cloud.model.tenants.TenantEntity
import de.solidblocks.cloud.model.tenants.TenantPurgeRepository
import de.solidblocks.cloud.model.tenants.TenantsRepository
import de.solidblocks.core.tenant.TenantDataManager
import de.solidblocks.core.tenant.TenantDeletable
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
    // every system that stores tenant data outside the database; see the wipe below
    private val tenantDataManagers: List<TenantDataManager>,
    // every family of entities below a tenant; see the delete request below. Lazy, because the
    // families are the entity services and one of them reaches back into this one.
    @param:Lazy private val tenantDeletables: List<TenantDeletable>,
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
                listOf(ErrorMessage(ErrorCodes.NAME_TAKEN, "name", "this name is too close to the name of an existing organization"))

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
     * Admin wipe: removes the tenant and everything below it - every [TenantDataManager]'s data
     * first, then the database rows (atomically, see [TenantPurgeRepository]) and the jobs.
     *
     * The external resources go first, because a retry needs the rows to find them again. Anything
     * that cannot be removed fails the whole wipe, leaving the tenant intact and re-runnable.
     *
     * Returns false when no tenant [name] exists; the name-keyed cleanups still run, so re-running
     * completes a wipe that failed after the external part.
     */
    fun delete(name: TenantName): Boolean {
        val tenant = repository.get(name, adminPermissions())
        if (tenant == null) {
            // without a row there is no resource id, so only the name-keyed data of a
            // half-wiped tenant can still be reached
            tenantDataManagers.forEach { it.deleteTenantData(name) }
            return false
        }

        wipe(tenant)
        return true
    }

    /**
     * Removes everything the tenant has and then the tenant: what every [TenantDataManager] stores
     * outside the database, then the database graph and the scheduled jobs.
     *
     * The external data goes first, because a retry needs the rows to find it again. Anything that
     * cannot be removed fails the wipe, which leaves the tenant intact and re-runnable.
     *
     * `deleted` is recorded between the two, so a wipe that fails at the purge is retried without
     * asking the data managers again. Both halves are idempotent even so, and the purge takes the
     * row this mark is on with it.
     */
    private fun wipe(tenant: TenantEntity) {
        if (tenant.deleted == null) {
            val failed =
                tenantDataManagers.filterNot { manager ->
                    // both keys: each system stores its data under one of them, and a failing
                    // one must not stop the rest from removing what they can
                    val byResourceId = manager.deleteTenantData(tenant.resourceId)
                    val byName = manager.deleteTenantData(tenant.name)
                    byResourceId && byName
                }

            check(failed.isEmpty()) {
                "${failed.map { it.system }} did not remove everything, keeping ${tenant.logText()} so the wipe can be retried"
            }

            repository.markDeleted(tenant.id)
        }

        // The data is gone by now, so a purge that fails leaves a row whose blobs are missing. The
        // wipe above is idempotent, so the delete can simply be retried; the resource id is what
        // finds the row's leftovers if it is not.
        val purge =
            runCatching { purgeRepository.purge(tenant.id) }.getOrElse {
                throw IllegalStateException(
                    "purging ${tenant.logText()} (${tenant.resourceId.id}) failed; its data is already removed, retry the delete",
                    it,
                )
            }
        logger.info { "purged ${tenant.logText()}: ${purge.entityIds.size} entities" }

        purge.entityIds.forEach { jobManager.deleteAllJobsFor(it) }

        // the tenant's page sites disappear from the proxy
        caddyProxyManager.reconcile()
    }

    /**
     * Records that the delete of the tenant was asked for and answers the row as it is now. Null
     * when [permissions] cannot see it. Asking twice is not an error; the request stands.
     *
     * Nothing is removed here. The diff and health check jobs are stopped, [TenantDestroyJob] takes
     * their place, and that job takes the tenant apart family by family before it wipes it. The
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
            logger.warn { "a job of ${tenant.logText()} outlived the stop, it retires itself on its next run" }
        }
        jobManager.createAndScheduleJobNow(tenant, TenantDestroyJob::class.java, tenantsConfiguration.diffCheckInterval)

        return repository.get(tenant.id, permissions)
    }

    /**
     * One step of the delete of [tenant], for [TenantDestroyJob]: the family that is next in the
     * delete order is asked to start, or the tenant is wiped once every family is done.
     *
     * One family per run. Each of them hands its entities to their own destroy jobs, which take
     * minutes, so there is nothing to gain from asking the next family in the same run. A family
     * that refuses part of its entities is asked again on the next run.
     */
    fun advanceDeletion(tenant: TenantEntity) {
        val families = tenantDeletables.sortedBy { it.stage }
        require(families.map { it.stage }.distinct().size == families.size) {
            "two families share a stage: ${families.map { "${it.what}=${it.stage}" }}"
        }

        // A tenant marked deleted is through the families already; only its purge is left.
        val waiting = if (tenant.deleted == null) families.firstOrNull { !it.isDeleted(tenant.id) } else null

        if (waiting != null) {
            val requested = waiting.requestDeletion(tenant.id)
            logger.info { "${tenant.logText()} waits for its ${waiting.what}, asked for the delete of $requested of them" }
            return
        }

        wipe(tenant)
    }

    fun list(permissions: ResourcePermissions): List<TenantEntity> = repository.list(permissions)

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
