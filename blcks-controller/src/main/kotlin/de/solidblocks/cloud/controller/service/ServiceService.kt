package de.solidblocks.cloud.controller.service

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
import de.solidblocks.cloud.controller.utils.validateName
import de.solidblocks.cloud.model.configuration.VersionedConfigurationsRepository
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.services.ServiceArtifactsRepository
import de.solidblocks.cloud.model.services.ServiceDeleteResult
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

        // The api's name rules, not only the model's: a service name ends up in a page host and
        // a bucket name, and the wizard's own name step is validated in the console alone.
        validateName(name).throwIfInvalid()

        val resourceGroup =
            resourceGroupService.getDefault(tenant, permissions)
                ?: throw IllegalStateException("tenant ${tenant.uuid} has no default resource group")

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

        val merged = (servicesRepository.getConfiguration(id, permissions) ?: emptyMap()) + configuration

        manager.validateOnUpdate(existing, merged).throwIfInvalid()

        val updated = servicesRepository.update(id, merged, permissions) ?: return null
        val service = updated.service
        updated.configurationVersion?.let { linkReferences(service, it, manager, merged) }

        activityLogService.scope(
            service,
            "configuration for ${service.logText()} updated to version ${updated.configurationVersion}",
        ) { scope ->
            manager.afterUpdate(service, merged, permissions).forEach {
                scope.log(it.severity, it.message)
            }
        }

        return service
    }

    /**
     * The repository settles what a soft delete implies - an active deployment or a link refuses
     * it, the domains it served are unassigned - and answers which; each answer is its own error
     * here. The type's manager then brings up to date what it derived from those assignments.
     */
    fun delete(
        id: ServiceId,
        permissions: ResourcePermissions,
    ): Boolean {
        val service = servicesRepository.get(id, permissions) ?: return false

        val name = service.name.name
        when (servicesRepository.markDeleted(id, permissions)) {
            ServiceDeleteResult.NotFound -> return false
            ServiceDeleteResult.Deployed ->
                refuse(ErrorCodes.SERVICE_DEPLOYED, "service '$name' cannot be deleted because it still has an active deployment")
            ServiceDeleteResult.Linked ->
                refuse(ErrorCodes.SERVICE_LINKED, "service '$name' cannot be deleted because another service links to it")
            ServiceDeleteResult.Deleted -> {}
        }

        // The delete is a soft one, so the row the entry hangs off stays and the entry stays
        // readable (ADR 0004). A deletion starts a loss, so it is a warning and not information.
        activityLogService.log(service, ActivityLogSeverity.warning, "${service.logText()} deleted")

        jobManager.deleteAllJobsForEntity(service)
        serviceManagerRegistry.byType(service.type)?.afterDelete(service, permissions)

        return true
    }

    private fun refuse(
        code: ErrorCodes,
        message: String,
    ): Nothing = throw ValidationErrorsException(listOf(ErrorMessage(code, "", message)))

    fun validateWizardStep(
        type: String,
        stepId: String,
        attributes: Map<String, Any>,
    ) {
        val manager = requireManager(type)
        manager.validateStep(stepId, attributes).throwIfInvalid()
    }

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
