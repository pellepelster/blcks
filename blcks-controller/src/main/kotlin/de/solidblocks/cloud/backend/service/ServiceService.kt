package de.solidblocks.cloud.backend.service

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.ErrorMessage
import de.solidblocks.base.SolidblocksServicesConfiguration
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.TenantId
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.backend.resourcegroup.ResourceGroupService
import de.solidblocks.cloud.controller.jobs.JobManager
import de.solidblocks.cloud.controller.utils.ValidationErrorsException
import de.solidblocks.cloud.controller.utils.throwIfInvalid
import de.solidblocks.cloud.model.configuration.VersionedConfigurationsRepository
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.services.ServiceArtifactsRepository
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.cloud.model.services.ServiceLinksRepository
import de.solidblocks.cloud.model.services.ServicesRepository
import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.annotation.PostConstruct
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class ServiceService(
    private val servicesRepository: ServicesRepository,
    private val serviceArtifactsRepository: ServiceArtifactsRepository,
    private val serviceLinksRepository: ServiceLinksRepository,
    private val resourceGroupService: ResourceGroupService,
    private val serviceManagerRegistry: ServiceManagerRegistry,
    private val jobManager: JobManager,
    private val activityLogService: ActivityLogService,
    private val servicesConfiguration: SolidblocksServicesConfiguration,
) {
    private val logger = KotlinLogging.logger {}

    @Transactional
    fun create(
        tenant: TenantId,
        type: String,
        name: String,
        configuration: Map<String, Any>,
        permissions: ResourcePermissions,
    ): ServiceEntity {
        val manager = requireManager(type)

        // resolved before validating: a manager's create rules can depend on the tenant
        // the service is headed for (see PagesService, whose bucket name is built from it)
        val resourceGroup =
            resourceGroupService.getDefault(tenant, permissions)
                ?: throw IllegalStateException("tenant ${tenant.uuid} has no default resource group")

        // what the manager seeds is part of the service from its first version on, so it is
        // validated, stored and reported like anything the caller sent
        val effective = manager.defaultConfiguration(configuration)

        manager.validateOnCreate(resourceGroup.tenant, name, effective).throwIfInvalid()

        return servicesRepository
            .create(resourceGroup.id, name, type, permissions, effective)
            .also { linkReferences(it, manager, effective) }
            .also {
                activityLogService.log(
                    it,
                    ActivityLogSeverity.info,
                    "${it.logText()} created ($type)",
                )
            }.also { manager.afterCreate(it, effective, permissions) }
            .also { createJobs(it) }
    }

    @PostConstruct
    fun createJobs() = jobManager.createJobsForExisting("service", { servicesRepository.list(adminPermissions()) }, ::createJobs)

    private fun createJobs(service: ServiceEntity) {
        logger.info { "creating jobs for ${service.logText()}" }
        jobManager.createAndScheduleJob(
            service,
            ServiceHealthCheckJob::class.java,
            servicesConfiguration.healthCheckInterval,
        )
        jobManager.createAndScheduleJob(
            service,
            ServiceDiffJob::class.java,
            servicesConfiguration.diffCheckInterval,
        )
    }

    fun list(
        tenant: TenantId,
        permissions: ResourcePermissions,
    ): List<ServiceEntity> = servicesRepository.list(tenant, permissions)

    fun listByType(
        tenant: TenantId,
        type: String,
        permissions: ResourcePermissions,
    ): List<ServiceEntity> = list(tenant, permissions).filter { it.type == type }

    fun get(
        id: ServiceId,
        permissions: ResourcePermissions,
    ): ServiceEntity? = servicesRepository.get(id, permissions)

    /**
     * The service's configuration as of [version], or the newest when it is null.
     *
     * [version] scopes the *stored* document only. A manager's [ServiceManager.configuration]
     * overlay is deliberately current state read from elsewhere - `PagesService` overlays its live
     * domain connections - and stays current here, because those connections are not part of a
     * service's configuration history. So this is a versioned read of what the editor wrote, not a
     * full snapshot of everything the service touched at the time.
     */
    fun getConfiguration(
        id: ServiceId,
        permissions: ResourcePermissions,
        version: Int? = null,
    ): Map<String, Any>? {
        val service = servicesRepository.get(id, permissions) ?: return null
        val configuration = servicesRepository.getConfiguration(id, permissions, version) ?: return null
        val manager = serviceManagerRegistry.byType(service.type) ?: return configuration
        return manager.configuration(service, configuration, permissions)
    }

    /** The stored configuration versions of the service, oldest first, or null when it does not exist. */
    fun listConfigurationVersions(
        id: ServiceId,
        permissions: ResourcePermissions,
    ): List<VersionedConfigurationsRepository.Version>? = servicesRepository.listConfigurationVersions(id, permissions)

    @Transactional
    fun update(
        id: ServiceId,
        configuration: Map<String, Any>,
        permissions: ResourcePermissions,
    ): ServiceEntity? {
        val existing = servicesRepository.get(id, permissions) ?: return null
        val manager = requireManager(existing.type)

        // Merged over the stored document rather than replacing it: a type-scoped endpoint posts
        // only the attributes it is about (java-spring's carries the selected artifact), and a
        // replace would drop every attribute the caller did not mention - the ports a service
        // listens on among them. An attribute that is posted wins, empty value included, so
        // clearing one still works.
        val merged = (servicesRepository.getConfiguration(id, permissions) ?: emptyMap()) + configuration

        manager.validateOnUpdate(existing, merged).throwIfInvalid()

        val updated = servicesRepository.update(id, merged, permissions) ?: return null
        val service = updated.service
        updated.configurationVersion?.let { linkReferences(service, it, manager, merged) }

        // the hook's messages hang under the update entry: what changed reads as one tree,
        // and a hook that throws rolls the whole tree back with the update
        activityLogService.scope(
            service,
            "configuration for ${service.logText()} was updated new version is ${updated.configurationVersion}",
        ) { scope ->
            manager.afterUpdate(service, merged, permissions).forEach {
                scope.log(it.severity, it.message)
            }
        }

        return service
    }

    /**
     * Soft-deletes the service, unless it still has an active deployment or another service still
     * links to it - in either case an unbound (field-less) validation error is raised. Returns
     * false when the service does not exist.
     */
    fun delete(
        id: ServiceId,
        permissions: ResourcePermissions,
    ): Boolean {
        val service = servicesRepository.get(id, permissions) ?: return false

        // a soft delete is not stopped by the link table's foreign key, so this is the guard: the
        // linking service would otherwise be deployed against a service that is gone
        if (serviceLinksRepository.isReferenced(id)) {
            throw ValidationErrorsException(
                listOf(
                    ErrorMessage(
                        ErrorCodes.SERVICE_LINKED,
                        "",
                        "service '${service.name.name}' cannot be deleted because another service links to it",
                    ),
                ),
            )
        }

        // The repository guard is the source of truth (DeploymentService depends on this service,
        // so asking it would be circular); translate its failure into the wire-error convention.
        try {
            return servicesRepository.markDeleted(id, permissions).also { deleted ->
                // a deleted service is invisible to the job's repository lookup, so its
                // recurring jobs would only log errors from here on
                if (deleted) {
                    jobManager.deleteAllJobsForEntity(service)
                }
            }
        } catch (_: IllegalStateException) {
            throw ValidationErrorsException(
                listOf(
                    ErrorMessage(
                        ErrorCodes.SERVICE_DEPLOYED,
                        "",
                        "service '${service.name.name}' cannot be deleted because it still has an active deployment",
                    ),
                ),
            )
        }
    }

    fun validateWizardStep(
        type: String,
        stepId: String,
        attributes: Map<String, Any>,
    ) {
        val manager = requireManager(type)
        manager.validateStep(stepId, attributes).throwIfInvalid()
    }

    /**
     * Records the artifacts and services a freshly created service's configuration references, in
     * the same transaction that wrote it - the document and the link rows are one fact stored
     * twice, so nothing may commit one without the other. The version is read back rather than
     * assumed: it is whatever the configuration write allocated.
     */
    private fun linkReferences(
        service: ServiceEntity,
        manager: ServiceManager,
        configuration: Map<String, Any>,
    ) {
        val version = servicesRepository.latestConfigurationVersion(service.id) ?: return
        linkReferences(service, version, manager, configuration)
    }

    private fun linkReferences(
        service: ServiceEntity,
        version: Int,
        manager: ServiceManager,
        configuration: Map<String, Any>,
    ) {
        serviceArtifactsRepository.link(service.id, version, manager.referencedArtifacts(configuration))
        serviceLinksRepository.link(service.id, service.resourceGroup.tenant.id, version, manager.referencedServices(configuration))
    }

    private fun requireManager(type: String): ServiceManager =
        serviceManagerRegistry.byType(type)
            ?: throw ValidationErrorsException(
                listOf(ErrorMessage(ErrorCodes.UNKNOWN_TYPE, "type", "unknown service type '$type'")),
            )
}
