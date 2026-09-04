package de.solidblocks.cloud.controller.service

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.ErrorMessage
import de.solidblocks.base.RandomSecrets
import de.solidblocks.base.SolidblocksServicesConfiguration
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.TenantId
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.backend.environment.EnvironmentService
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
import de.solidblocks.core.secret.SecretService
import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.annotation.PostConstruct
import org.springframework.context.annotation.Lazy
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
    private val environmentService: EnvironmentService,
    private val secretService: SecretService,
    // lazy: the deployment service owns the service/environment pair and depends on this one
    @param:Lazy private val deploymentService: DeploymentService,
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
     * Mints the next generation of every secret the type keeps for the service in [environment],
     * and writes a configuration version that carries them.
     *
     * The version bump is the whole of what makes the rotation reachable. A deployment pins the
     * generations it rolled out with (ADR 0005), so the running one keeps answering with the
     * secrets its machine was given - which is what stops a rotation from reporting a healthy
     * service broken. What rolls the new secrets out is the deployment of the version written
     * here, and a redeploy of the version already running is refused, so without a version of its
     * own a rotation would have no way to reach the machine at all.
     *
     * The document is the current one, written again: nothing about the configuration changed, and
     * a version is what a deployment can be pinned to. The references of that version are recorded
     * like any other version's, so a deployment of it finds the artifact and the links the one
     * before it had.
     *
     * Rotating an environment the service has never run in is refused rather than quietly minting
     * secrets for a pair that does not exist. Null when [permissions] cannot see the service.
     */
    @Transactional
    fun rotateSecrets(
        id: ServiceId,
        environment: EnvironmentId,
        permissions: ResourcePermissions,
    ): SecretRotation? {
        val service = servicesRepository.get(id, permissions) ?: return null
        val manager = requireManager(service.type)

        if (!manager.supportsSecretRotation) {
            refuse(
                ErrorCodes.SECRET_ROTATION_NOT_SUPPORTED,
                "service type '${service.type}' keeps no secrets of its own, so there is nothing to rotate",
            )
        }

        val environmentEntity =
            environmentService.get(environment, permissions)
                ?: refuse(ErrorCodes.UNKNOWN_ENVIRONMENT, "environment '${environment.uuid}' is not one of this account's")

        val serviceEnvironment =
            deploymentService.serviceEnvironment(id, environment, permissions)
                ?: refuse(
                    ErrorCodes.SERVICE_NOT_IN_ENVIRONMENT,
                    "service '${service.name.name}' has never run in environment '${environmentEntity.name.name}', " +
                        "so it holds no secrets there",
                )

        val configuration = servicesRepository.getConfiguration(id, permissions) ?: emptyMap()
        val secrets = manager.secrets(serviceEnvironment, configuration)

        secrets.forEach {
            // A secret the pair never got - a role added to the configuration after the last
            // deployment - is created rather than rotated: there is no generation to retire, and
            // refusing the whole rotation over one of them helps nobody.
            if (secretService.get(it, serviceEnvironment.id) == null) {
                secretService.create(it, serviceEnvironment.id, RandomSecrets.urlSafeToken())
            } else {
                secretService.rotate(it, serviceEnvironment.id, RandomSecrets.urlSafeToken())
            }
        }

        val updated =
            servicesRepository.update(id, configuration, permissions)
                ?: throw IllegalStateException("${service.logText()} could not be given a version for its rotated secrets")
        val version =
            updated.configurationVersion
                ?: throw IllegalStateException("${service.logText()} was updated without a configuration version")

        linkReferences(updated.service, version, manager, configuration)

        // A rotation retires what the clients of the service hold, so it is a warning and not
        // information. The secret names stay out of the line: the count says what happened, and a
        // name of a parameterised password would put a role name into the log for nothing.
        activityLogService.log(
            updated.service,
            ActivityLogSeverity.warning,
            "${secrets.size} secret(s) of ${service.logText()} rotated in ${environmentEntity.logText()}; " +
                "configuration version $version carries them, deploy it to roll them out",
        )

        return SecretRotation(version, secrets.size)
    }

    /** What a rotation did: the version that carries the new secrets, and how many it made. */
    data class SecretRotation(
        val version: Int,
        val secrets: Int,
    )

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
