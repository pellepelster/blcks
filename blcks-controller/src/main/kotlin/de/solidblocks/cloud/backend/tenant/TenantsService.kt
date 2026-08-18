package de.solidblocks.cloud.backend.tenant

import de.solidblocks.base.ErrorMessage
import de.solidblocks.base.SolidblocksBaseConfiguration
import de.solidblocks.cloud.backend.caddy.CaddyProxyManager
import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.backend.error.throwIfInvalid
import de.solidblocks.cloud.backend.jobs.JobManager
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.backend.resourcegroup.ResourceGroupService
import de.solidblocks.cloud.backend.validation.validateName
import de.solidblocks.cloud.model.ModelConstants
import de.solidblocks.cloud.model.ModelConstants.DEFAULT_RESOURCE_GROUP_NAME
import de.solidblocks.cloud.model.entities.TenantName
import de.solidblocks.cloud.model.entities.TenantResourceId
import de.solidblocks.cloud.model.entities.logText
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.tenants.TenantEntity
import de.solidblocks.cloud.model.tenants.TenantPurgeRepository
import de.solidblocks.cloud.model.tenants.TenantsRepository
import de.solidblocks.core.tenant.TenantDataManager
import de.solidblocks.core.utils.isOpenApiProfile
import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.annotation.PostConstruct
import org.springframework.context.annotation.Lazy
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
    private val purgeRepository: TenantPurgeRepository,
    // every system that stores tenant data outside the database; see the wipe below
    private val tenantDataManagers: List<TenantDataManager>,
    // reaches back into the service layer, which collects the service managers
    @Lazy private val caddyProxyManager: CaddyProxyManager,
) {
    private val logger = KotlinLogging.logger {}

    fun validate(name: String) = validateName(name)

    /**
     * Whether [name] is still free to take. Beyond being unique it must not be another
     * tenant's name cut at a dash, nor have one as its own prefix: a page's data lives in
     * a `<tenant name>-<page name>` bucket, so `acme` and `acme-my` can mint the very same
     * bucket name from two different pages (`acme` + `my-site`, `acme-my` + `site`) and
     * nothing in the name says which of them owns it (see `PagesService.pageForBucket`).
     * Keeping the names free of one another as prefixes is what keeps that bucket name
     * decodable - and it is checked here, where one of the two names does not exist yet,
     * because by the time both pages exist there is no fair way to pick a loser.
     *
     * Only names taken from here on are constrained; a pair that predates the rule stays
     * as it is, and the resolver refuses to resolve what it cannot tell apart.
     */
    fun validateAvailability(name: String): List<ErrorMessage> =
        if (repository.list(adminPermissions()).any { it.name.name.sharesBucketNamespaceWith(name) }) {
            listOf(ErrorMessage("NAME_TAKEN", "name", "this name is too close to the name of an existing organization"))
        } else {
            emptyList()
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

        val purge = purgeRepository.purge(tenant.id)
        logger.info { "purged ${tenant.logText()}: ${purge.entityIds.size} entities" }

        purge.entityIds.forEach { jobManager.deleteAllJobsFor(it) }

        // the tenant's page sites disappear from the proxy
        caddyProxyManager.reconcile()

        return true
    }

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
