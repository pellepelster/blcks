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
import de.solidblocks.cloud.model.tenants.TenantEntity
import de.solidblocks.cloud.model.tenants.TenantPurgeRepository
import de.solidblocks.cloud.model.tenants.TenantsRepository
import de.solidblocks.core.tenant.TenantDataManager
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
    // reaches back into the service layer, which collects the service managers
    @Lazy private val caddyProxyManager: CaddyProxyManager,
) {
    private val logger = KotlinLogging.logger {}

    companion object {
        /**
         * The prefix blcks keeps for itself. A tenant name becomes a dns label under the root
         * domain (`<page name>.<tenant name>.<root domain>`) and the first segment of bucket and
         * network names, which is where the hosts and the buckets of blcks itself already are,
         * so a tenant that starts with this prefix can make a name that belongs to blcks.
         */
        const val RESERVED_NAME_PREFIX = "blcks"
    }

    fun validate(name: String) = validateName(name)

    /**
     * Whether [name] is still free to take. It must not start with [RESERVED_NAME_PREFIX], and
     * beyond being unique it must not be another tenant's name cut at a dash, nor have one as
     * its own prefix: a page's data lives in a `<tenant name>-<page name>` bucket, so `acme`
     * and `acme-my` can mint the very same bucket name from two different pages (`acme` +
     * `my-site`, `acme-my` + `site`) and nothing in the name says which of them owns it (see
     * `PagesService.pageForBucket`). Keeping the names free of one another as prefixes is what
     * keeps that bucket name decodable - and it is checked here, where one of the two names
     * does not exist yet, because by the time both pages exist there is no fair way to pick a
     * loser.
     *
     * Only names taken from here on are constrained; a pair that predates the rule stays
     * as it is, and the resolver refuses to resolve what it cannot tell apart.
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
     * Admin wipe: removes the tenant and everything below it - first every
     * [TenantDataManager]'s data (page storage, Keycloak, …), then the database rows
     * (atomically, see [TenantPurgeRepository]) and the entities' scheduled jobs.
     *
     * The external resources go first because the rows are what a retry would need
     * to find them again: deleting the rows while data is still out there strands it
     * for good. So anything that cannot be removed fails the whole wipe, leaving the
     * tenant intact and re-runnable, and the rows are only dropped once every manager
     * reports its side gone.
     *
     * Returns false when no tenant [name] exists; the name-keyed cleanups still run
     * then, so re-running completes a wipe that failed after the external part.
     */
    fun delete(name: TenantName): Boolean {
        val tenant = repository.get(name, adminPermissions())
        if (tenant == null) {
            // without a row there is no resource id, so only the name-keyed data of a
            // half-wiped tenant can still be reached
            tenantDataManagers.forEach { it.deleteTenantData(name) }
            return false
        }

        val failed =
            tenantDataManagers.filterNot { manager ->
                // both keys: each system stores its data under one of them, and a failing
                // one must not stop the rest from removing what they can
                val byResourceId = manager.deleteTenantData(tenant.resourceId)
                val byName = manager.deleteTenantData(name)
                byResourceId && byName
            }

        check(failed.isEmpty()) {
            "${failed.map { it.system }} did not remove everything, keeping ${tenant.logText()} so the wipe can be retried"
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

        return true
    }

    fun list(permissions: ResourcePermissions): List<TenantEntity> = repository.list(permissions)

    @PostConstruct
    fun createJobs() = jobManager.createJobsForExisting("tenant", { repository.list(adminPermissions()) }, ::createJobs)

    private fun createJobs(tenant: TenantEntity) {
        logger.info { "creating jobs for ${tenant.logText()}" }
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
