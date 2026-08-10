package de.solidblocks.cloud.backend.tenant

import de.solidblocks.base.SolidblocksBaseConfiguration
import de.solidblocks.base.throwIfHasErrors
import de.solidblocks.cloud.backend.caddy.CaddyProxyManager
import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.backend.jobs.JobManager
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.backend.resourcegroup.ResourceGroupService
import de.solidblocks.cloud.backend.service.PagesService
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
import de.solidblocks.core.utils.isOpenApiProfile
import de.solidblocks.keycloak.KeycloakManager
import de.solidblocks.s3.storage.S3StorageBackend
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
    private val keycloakManager: KeycloakManager,
    private val s3StorageBackend: S3StorageBackend,
    // reaches back into the service layer, which collects the service managers
    @Lazy private val caddyProxyManager: CaddyProxyManager,
) {
    private val logger = KotlinLogging.logger {}

    fun validate(name: String) = validateName(name)

    @Transactional
    fun create(
        name: String,
        permissions: ResourcePermissions,
        resourceId: TenantResourceId = TenantResourceId(ModelConstants.newResourceId()),
    ): TenantEntity {
        validate(name).throwIfHasErrors()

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
     * Admin wipe: removes the tenant and everything below it — the database rows
     * (atomically, see [TenantPurgeRepository]), the entities' scheduled jobs, the
     * page services' bucket data, and the Keycloak group with all its members.
     * The external cleanups run after the database commit and are best-effort.
     * Returns false when no tenant [name] exists; the Keycloak cleanup still runs
     * then, so re-running completes a wipe that failed after the database part.
     */
    fun delete(name: TenantName): Boolean {
        val tenant = repository.get(name, adminPermissions())
        if (tenant == null) {
            keycloakManager.deleteGroupWithMembers(name.name)
            return false
        }

        val purge = purgeRepository.purge(tenant.id)
        logger.info { "purged ${tenant.logText()}: ${purge.entityIds.size} entities" }

        purge.entityIds.forEach { jobManager.deleteAllJobsFor(it) }

        purge.services
            .filter { it.type == PagesService.TYPE }
            .forEach { s3StorageBackend.deleteBucket(PagesService.bucket(name.name, it.name)) }

        keycloakManager.deleteGroupWithMembers(name.name)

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
