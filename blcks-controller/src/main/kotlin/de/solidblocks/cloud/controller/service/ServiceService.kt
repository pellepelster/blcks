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
import de.solidblocks.cloud.controller.utils.quotedNames
import de.solidblocks.cloud.controller.utils.throwIfInvalid
import de.solidblocks.cloud.controller.utils.validateName
import de.solidblocks.cloud.model.Page
import de.solidblocks.cloud.model.configuration.VersionedConfigurationsRepository
import de.solidblocks.cloud.model.db.tables.references.SERVICES
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.services.ServiceArtifactsRepository
import de.solidblocks.cloud.model.services.ServiceDeleteResult
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.cloud.model.services.ServiceLinksRepository
import de.solidblocks.cloud.model.services.ServicesRepository
import de.solidblocks.core.secret.SecretService
import de.solidblocks.core.tenant.TenantDeletionStages
import de.solidblocks.core.tenant.TenantDeletionStep
import de.solidblocks.core.tenant.TenantDeletionTarget
import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.annotation.PostConstruct
import org.jooq.impl.DSL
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
) : TenantDeletionStep {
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

        // The partial unique index refuses a duplicate too, but as a constraint violation the
        // console can only show as a failed create; answered here, it lands on the name field.
        if (servicesRepository.list(resourceGroup.id, permissions).any { it.name.name == name }) {
            throw ValidationErrorsException(listOf(nameTaken()))
        }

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

    /** The one wording for a name the resource group already uses, among the services not deleted. */
    private fun nameTaken() = ErrorMessage(ErrorCodes.NAME_TAKEN, "name", "a service with this name already exists")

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
    ): List<ServiceEntity> = servicesRepository.list(tenant, type, permissions)

    /** The services of one type across every tenant the permissions reach, in one read. */
    fun listByType(
        type: String,
        permissions: ResourcePermissions,
    ): List<ServiceEntity> = servicesRepository.list(type, permissions)

    /**
     * One page of the tenant's services, by name. [type] narrows the page to one service type, and
     * narrows it in the query rather than after it, so a page is full whenever there is more to
     * show. [name] narrows it to the services whose name contains it, ignoring case; `%` and `_`
     * in it match only themselves.
     */
    fun page(
        tenant: TenantId,
        permissions: ResourcePermissions,
        page: Int,
        pageSize: Int,
        type: String? = null,
        name: String? = null,
    ): Page<ServiceEntity> =
        servicesRepository.page(
            permissions = permissions,
            filter =
                SERVICES.TENANT
                    .eq(tenant.uuid)
                    .and(type?.let { SERVICES.TYPE.eq(it) } ?: DSL.noCondition())
                    .and(name?.let { SERVICES.NAME.containsIgnoreCase(it) } ?: DSL.noCondition()),
            page = page,
            pageSize = pageSize,
        )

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

    /** One page of the configuration versions, newest first, or null when [id] is not visible. */
    fun pageConfigurationVersions(
        id: ServiceId,
        permissions: ResourcePermissions,
        page: Int,
        pageSize: Int,
    ): Page<VersionedConfigurationsRepository.Version>? = servicesRepository.pageConfigurationVersions(id, permissions, page, pageSize)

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
     * The version bump is what makes the rotation reachable. A deployment pins the generations it
     * was made with, so the running one keeps answering with the secrets its server was given. The
     * deployment of the version written here rolls the new ones out, and a redeploy of the running
     * version is refused, so without its own version a rotation would never reach the server.
     *
     * The document is the current one written again: nothing about the configuration changed, and
     * a version is what a deployment pins. Its references are recorded like any other version's.
     *
     * Rotating an environment the service never ran in is refused. Null when [permissions] cannot
     * see the service.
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
                ?: refuse(ErrorCodes.UNKNOWN_ENVIRONMENT, "the selected environment is not one of the environments of this account")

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
     * The repository settles what a soft delete implies - an active deployment, an undeploy that is
     * not complete, a machine still being destroyed or a link refuses it, the domains it served are unassigned - and answers which, and each answer is its own
     * error here. The type's manager then updates what it derived from those assignments.
     */
    fun delete(
        id: ServiceId,
        permissions: ResourcePermissions,
        ignoreLinks: Boolean = false,
    ): Boolean {
        val service = servicesRepository.get(id, permissions) ?: return false

        val name = service.name.name
        when (servicesRepository.markDeleted(id, permissions, ignoreLinks = ignoreLinks)) {
            ServiceDeleteResult.NotFound -> return false
            ServiceDeleteResult.Deployed ->
                refuse(
                    ErrorCodes.SERVICE_DEPLOYED,
                    "service '$name' cannot be deleted because it is still deployed in " +
                        "${quotedNames(servicesRepository.deployedEnvironmentNames(id))}; delete those deployments first",
                )
            ServiceDeleteResult.Undeploying ->
                refuse(
                    ErrorCodes.DEPLOYMENT_UNDEPLOYING,
                    "service '$name' cannot be deleted while a deployment of it is being deleted; delete it once that is complete",
                )
            ServiceDeleteResult.ServerDeleting ->
                refuse(
                    ErrorCodes.SERVER_DELETING,
                    "service '$name' cannot be deleted while a server of it is being deleted; delete it once the server is gone",
                )
            ServiceDeleteResult.Linked ->
                refuse(
                    ErrorCodes.SERVICE_LINKED,
                    "service '$name' cannot be deleted because it is linked from " +
                        "${quotedNames(servicesRepository.linkingServiceNames(id))}; remove those links first",
                )
            ServiceDeleteResult.Deleted -> {}
        }

        // The delete is a soft one, so the row the entry hangs off stays and the entry stays
        // readable. A deletion starts a loss, so it is a warning and not information.
        activityLogService.log(service, ActivityLogSeverity.warning, "${service.logText()} deleted")

        jobManager.deleteAllJobsForEntity(service)
        serviceManagerRegistry.byType(service.type)?.afterDelete(service, permissions)

        return true
    }

    override val what = "services"

    override val stage = TenantDeletionStages.SERVICES

    /**
     * Deletes every service the tenant still has, for the tenant delete. The links of the tenant
     * are ignored, because the service that configured them goes as well (see
     * [ServicesRepository.markDeleted]). A service that still has an active deployment, or a machine
     * that is being destroyed, is left for the next run of the tenant's destroy job; the deployments go before the services.
     */
    override fun requestDeletion(tenant: TenantDeletionTarget): Int =
        servicesRepository.list(tenant.id, adminPermissions()).count { service ->
            runCatching { delete(service.id, adminPermissions(), ignoreLinks = true) }
                .onFailure { logger.info { "${service.logText()} not deleted: ${it.message}" } }
                .getOrDefault(false)
        }

    /** Done once every service of the tenant is soft-deleted; the rows stay until the purge. */
    override fun isDeleted(tenant: TenantDeletionTarget) = servicesRepository.list(tenant.id, adminPermissions()).isEmpty()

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
