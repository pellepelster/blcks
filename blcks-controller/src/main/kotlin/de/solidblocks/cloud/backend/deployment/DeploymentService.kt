package de.solidblocks.cloud.backend.deployment

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.ErrorMessage
import de.solidblocks.base.SolidblocksDeploymentsConfiguration
import de.solidblocks.base.entities.DeploymentId
import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.ServerId
import de.solidblocks.base.entities.ServerTypeId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.TenantId
import de.solidblocks.cloud.api.resources.BaseInfrastructureResource
import de.solidblocks.cloud.api.resources.ResourceGroup
import de.solidblocks.cloud.backend.ansible.AnsibleEventsService
import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.backend.server.ServerService
import de.solidblocks.cloud.backend.servertype.ServerTypeService
import de.solidblocks.cloud.controller.jobs.DeletionDecision
import de.solidblocks.cloud.controller.jobs.JobManager
import de.solidblocks.cloud.controller.providers.ProviderCredentialsService
import de.solidblocks.cloud.controller.provisioner.AnsibleTarget
import de.solidblocks.cloud.controller.provisioner.ProviderCredentials
import de.solidblocks.cloud.controller.service.ServiceManagerRegistry
import de.solidblocks.cloud.controller.service.ServiceService
import de.solidblocks.cloud.controller.service.model.DeploymentPlacement
import de.solidblocks.cloud.controller.utils.EntityNotFoundException
import de.solidblocks.cloud.controller.utils.ValidationErrorsException
import de.solidblocks.cloud.controller.utils.throwIfInvalid
import de.solidblocks.cloud.model.Page
import de.solidblocks.cloud.model.db.tables.references.DEPLOYMENTS
import de.solidblocks.cloud.model.deployments.DeploymentDeletionResult
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.deployments.DeploymentsRepository
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.providers.ProviderEntity
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.servertypes.ServerTypeEntity
import de.solidblocks.cloud.model.serviceenvironments.ServiceEnvironmentEntity
import de.solidblocks.cloud.model.serviceenvironments.ServiceEnvironmentsRepository
import de.solidblocks.core.tenant.TenantDeletionStages
import de.solidblocks.core.tenant.TenantDeletionStep
import de.solidblocks.core.tenant.TenantDeletionTarget
import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.annotation.PostConstruct
import org.jooq.impl.DSL
import org.springframework.context.annotation.Lazy
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager

@Service
class DeploymentService(
    private val deploymentsRepository: DeploymentsRepository,
    private val serviceService: ServiceService,
    @param:Lazy private val serviceManagerRegistry: ServiceManagerRegistry,
    private val serverService: ServerService,
    private val serverTypeService: ServerTypeService,
    private val environmentService: EnvironmentService,
    private val activityLogService: ActivityLogService,
    private val jobManager: JobManager,
    private val ansibleEventsService: AnsibleEventsService,
    private val serviceEnvironmentsRepository: ServiceEnvironmentsRepository,
    private val deploymentSecretService: DeploymentSecretService,
    private val deploymentsConfiguration: SolidblocksDeploymentsConfiguration,
    private val providerCredentialsService: ProviderCredentialsService,
) : TenantDeletionStep {
    private val logger = KotlinLogging.logger {}

    companion object {
        private const val SERVER_TYPE_FIELD = ServerService.SERVER_TYPE_FIELD
        private const val VERSION_FIELD = "version"
    }

    fun list(permissions: ResourcePermissions): List<DeploymentEntity> = deploymentsRepository.list(permissions)

    fun page(
        permissions: ResourcePermissions,
        page: Int,
        pageSize: Int,
        activeOnly: Boolean,
        service: ServiceId? = null,
    ): Page<DeploymentEntity> =
        deploymentsRepository.page(
            permissions = permissions,
            filter =
                DSL
                    .noCondition()
                    .and(if (activeOnly) DeploymentsRepository.ACTIVE else DSL.noCondition())
                    .and(service?.let { DEPLOYMENTS.SERVICE.eq(it.uuid) } ?: DSL.noCondition()),
            page = page,
            pageSize = pageSize,
        )

    fun list(
        service: ServiceId,
        permissions: ResourcePermissions,
    ): List<DeploymentEntity> = deploymentsRepository.list(service, permissions)

    fun listActive(permissions: ResourcePermissions): List<DeploymentEntity> = deploymentsRepository.activeDeployments(permissions)

    fun listActiveByEnvironmentName(
        service: ServiceId,
        permissions: ResourcePermissions,
    ): List<DeploymentEntity> = deploymentsRepository.activeDeploymentsByEnvironmentName(service, permissions)

    fun listActive(
        service: ServiceId,
        permissions: ResourcePermissions,
    ): List<DeploymentEntity> = deploymentsRepository.activeDeployments(service, permissions)

    fun listActive(
        tenant: TenantId,
        permissions: ResourcePermissions,
    ): List<DeploymentEntity> = deploymentsRepository.activeDeployments(tenant, permissions)

    fun listActive(
        environment: EnvironmentId,
        permissions: ResourcePermissions,
    ): List<DeploymentEntity> = deploymentsRepository.activeDeployments(environment, permissions)

    fun get(
        id: DeploymentId,
        permissions: ResourcePermissions,
    ): DeploymentEntity? = deploymentsRepository.get(id, permissions)

    fun serviceEnvironment(
        service: ServiceId,
        environment: EnvironmentId,
        permissions: ResourcePermissions,
    ): ServiceEnvironmentEntity? = serviceEnvironmentsRepository.get(service, environment, permissions)

    fun get(
        id: DeploymentResourceId,
        permissions: ResourcePermissions,
    ): DeploymentEntity? = deploymentsRepository.get(id, permissions)

    @Transactional
    fun create(
        service: ServiceId,
        environment: EnvironmentId,
        version: Int?,
        permissions: ResourcePermissions,
        serverType: ServerTypeId? = null,
    ): DeploymentEntity {
        val entity =
            serviceService.get(service, permissions)
                ?: throw EntityNotFoundException("unknown service '${service.uuid}'")

        val environmentEntity =
            environmentService.get(environment, permissions)
                ?: throw EntityNotFoundException("unknown environment '${environment.uuid}'")

        val effectiveVersion =
            if (version != null) {
                if (version !in 0..entity.version) {
                    throw ValidationErrorsException(
                        listOf(
                            ErrorMessage(
                                ErrorCodes.INVALID_VALUE,
                                VERSION_FIELD,
                                "service '${entity.name.name}' has no configuration version $version",
                            ),
                        ),
                    )
                }
                version
            } else {
                entity.version
            }

        val resolvedServerType =
            serverType?.let {
                serverTypeService.get(it, permissions)
                    ?: throw ValidationErrorsException(
                        listOf(ErrorMessage(ErrorCodes.INVALID_VALUE, SERVER_TYPE_FIELD, "unknown server type")),
                    )
            }

        deploymentsRepository.activeDeployment(environment, service, permissions)?.let {
            if (it.deletionRequested != null) {
                throw ValidationErrorsException(
                    listOf(
                        ErrorMessage(
                            ErrorCodes.DEPLOYMENT_UNDEPLOYING,
                            "",
                            "service '${entity.name.name}' is being deleted from environment " +
                                "'${environmentEntity.name.name}'; deploy it again once the delete is complete",
                        ),
                    ),
                )
            }

            if (it.version == effectiveVersion) {
                throw ValidationErrorsException(
                    listOf(
                        ErrorMessage(
                            ErrorCodes.ALREADY_DEPLOYED,
                            "",
                            "service '${entity.name.name}' already runs version $effectiveVersion in environment " +
                                "'${environmentEntity.name.name}'",
                        ),
                    ),
                )
            }
        }

        val manager =
            serviceManagerRegistry.byType(entity.type)
                ?: throw ValidationErrorsException(
                    listOf(
                        ErrorMessage(
                            ErrorCodes.UNKNOWN_TYPE,
                            "",
                            "service '${entity.name.name}' has the unknown type '${entity.type}' and cannot be deployed",
                        ),
                    ),
                )
        val configuration = serviceService.getConfiguration(service, permissions, effectiveVersion).orEmpty()

        val requiresServer = manager.requiresServer

        val pair = serviceEnvironmentsRepository.get(service, environment, permissions)

        pair
            ?.server
            ?.let { serverService.get(it.id, permissions)?.server }
            ?.takeIf { it.deletionRequested != null }
            ?.let { going ->
                throw ValidationErrorsException(
                    listOf(
                        ErrorMessage(
                            ErrorCodes.SERVER_DELETING,
                            "",
                            "the server '${going.name.name}' of service '${entity.name.name}' in environment " +
                                "'${environmentEntity.name.name}' is still being deleted; deploy again once it is gone",
                        ),
                    ),
                )
            }

        val placement =
            DeploymentPlacement(
                environmentEntity,
                provider(pair, requiresServer, resolvedServerType, permissions),
            )

        manager.validateOnDeploy(entity, configuration, placement).throwIfInvalid()

        val serviceEnvironment = serviceEnvironmentsRepository.create(service, environment, permissions)

        val pinnedServer = serviceEnvironment.server
        val pinned = pinnedServer != null

        val server =
            when {
                !requiresServer && serverType != null ->
                    throw ValidationErrorsException(
                        listOf(
                            ErrorMessage(
                                ErrorCodes.REJECTED,
                                SERVER_TYPE_FIELD,
                                "service type '${entity.type}' runs on shared infrastructure and takes no server",
                            ),
                        ),
                    )

                !requiresServer -> null

                serverType != null && pinnedServer != null ->
                    throw ValidationErrorsException(
                        listOf(
                            ErrorMessage(
                                ErrorCodes.ALREADY_DEPLOYED,
                                SERVER_TYPE_FIELD,
                                "service '${entity.name.name}' has the server " +
                                    "'${pinnedServer.name.name}' in environment " +
                                    "'${environmentEntity.name.name}', so this deployment goes on that server",
                            ),
                        ),
                    )

                serverType != null ->
                    serverService
                        .createForDeployment(environmentEntity, entity, serverType, serviceEnvironment, permissions)
                        .server.id

                pinned -> null

                else ->
                    throw ValidationErrorsException(
                        listOf(
                            ErrorMessage(
                                ErrorCodes.REQUIRED,
                                SERVER_TYPE_FIELD,
                                "service type '${entity.type}' runs on a server, so the first deployment has to name a server type",
                            ),
                        ),
                    )
            }

        manager.beforeDeploy(serviceEnvironment, configuration, permissions)

        val deployment = deploymentsRepository.create(service, environment, permissions, effectiveVersion)

        deploymentSecretService.pin(deployment.id, serviceEnvironment.id, manager.secrets(serviceEnvironment, configuration))
        activityLogService.log(
            deployment,
            ActivityLogSeverity.info,
            "deployment created for service '${deployment.service.name.name}' " +
                "(version ${deployment.version}) in ${deployment.environment.logText()}",
        )

        deploymentsRepository.previousDeployment(deployment.id, permissions)?.let { previous ->
            if (!jobManager.stopAndDeleteAllJobsForEntity(previous)) {
                throw DeploymentBusyException(
                    "a provisioning run of the deployment '${previous.resourceId.id}' this would supersede is still in flight; " +
                        "retry once it finished",
                )
            }

            restoreJobsIfRolledBack(previous)
        }
        createJobs(deployment)
        jobManager.scheduleOneShot(deployment, DeploymentDiffJob::class.java)

        return deployment
    }

    fun requestDeletion(
        id: DeploymentId,
        permissions: ResourcePermissions,
        ignoreLinks: Boolean = false,
    ): DeploymentEntity? {
        val deployment = deploymentsRepository.get(id, permissions) ?: return null

        when (val result = deploymentsRepository.requestDeletion(id, permissions, ignoreLinks = ignoreLinks)) {
            DeploymentDeletionResult.NotFound -> return null
            DeploymentDeletionResult.NotActive ->
                refuse(ErrorCodes.DEPLOYMENT_NOT_ACTIVE, "${deployment.logText()} is superseded or deleted, there is nothing to delete")
            DeploymentDeletionResult.TakeoutPending ->
                refuse(
                    ErrorCodes.TAKEOUT_PENDING,
                    "${deployment.logText()} has a takeout in progress; delete it once the takeout is finished",
                )
            is DeploymentDeletionResult.Linked ->
                refuse(
                    ErrorCodes.SERVICE_LINKED,
                    "service '${result.linkingService.name}' runs in ${deployment.environment.logText()} and links to " +
                        "'${deployment.service.name.name}', so it cannot be deleted",
                )
            DeploymentDeletionResult.AlreadyRequested -> return deployment
            DeploymentDeletionResult.Requested -> {}
        }

        activityLogService.log(
            deployment,
            ActivityLogSeverity.warning,
            "delete requested for ${deployment.logText()}",
        )

        startDestroy(deployment)

        return deploymentsRepository.get(id, permissions)
    }

    private fun startDestroy(deployment: DeploymentEntity) {
        if (!jobManager.stopAndDeleteAllJobsForEntity(deployment)) {
            logger.warn { "a job of ${deployment.logText()} outlived the stop, it removes itself on its next run" }
        }
        jobManager.createAndScheduleJobNow(deployment, DeploymentDestroyJob::class.java, deploymentsConfiguration.diffCheckInterval)
    }

    override val what = "deployments"

    override val stage = TenantDeletionStages.DEPLOYMENTS

    override fun requestDeletion(tenant: TenantDeletionTarget): Int =
        deploymentsRepository
            .activeDeployments(tenant.id, adminPermissions())
            .filter { it.deletionRequested == null }
            .count { deployment ->
                runCatching { requestDeletion(deployment.id, adminPermissions(), ignoreLinks = true) != null }
                    .onFailure { logger.info { "no delete requested for ${deployment.logText()}: ${it.message}" } }
                    .getOrDefault(false)
            }

    override fun isDeleted(tenant: TenantDeletionTarget) = deploymentsRepository.activeDeployments(tenant.id, adminPermissions()).isEmpty()

    fun markDeleted(
        deployment: DeploymentEntity,
        skipped: List<BaseInfrastructureResource<*>>,
    ) {
        val completion = deploymentsRepository.markDeleted(deployment.id)
        if (!completion.marked) {
            logger.warn { "${deployment.logText()} was not marked deleted, it is not being deleted or is deleted already" }
            return
        }

        if (skipped.isNotEmpty()) {
            activityLogService.log(
                deployment,
                ActivityLogSeverity.warning,
                "left behind, no provisioner destroys them: ${skipped.joinToString { it.logText() }}",
            )
        }

        activityLogService.log(
            deployment,
            ActivityLogSeverity.info,
            "${deployment.logText()} deleted",
        )

        completion.servers.forEach { server ->
            serverService.get(server, adminPermissions())?.let {
                activityLogService.log(
                    it.server,
                    ActivityLogSeverity.warning,
                    "delete requested for ${it.server.logText()}, the deployment of the last service on it was deleted",
                )
            }

            serverService.startDestroy(server)
        }
    }

    private fun refuse(
        code: ErrorCodes,
        message: String,
    ): Nothing = throw ValidationErrorsException(listOf(ErrorMessage(code, "", message)))

    private fun provider(
        serviceEnvironment: ServiceEnvironmentEntity?,
        requiresServer: Boolean,
        serverType: ServerTypeEntity?,
        permissions: ResourcePermissions,
    ): ProviderEntity? {
        if (!requiresServer) return null

        serviceEnvironment?.server?.let {
            return serverService.get(it.id, permissions)?.serverType?.provider
        }

        return serverType?.provider
    }

    @PostConstruct
    fun createJobs() =
        jobManager.createJobsForExisting(
            "deployment",
            { deploymentsRepository.activeDeployments(adminPermissions()) },
            ::createJobs,
        )

    private fun restoreJobsIfRolledBack(previous: DeploymentEntity) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return
        }

        TransactionSynchronizationManager.registerSynchronization(
            object : TransactionSynchronization {
                override fun afterCompletion(status: Int) {
                    if (status == TransactionSynchronization.STATUS_COMMITTED) {
                        return
                    }

                    logger.warn { "the deployment superseding ${previous.logText()} was rolled back, giving it its jobs back" }
                    runCatching { createJobs(previous) }
                        .onFailure { logger.error(it) { "could not give ${previous.logText()} its jobs back" } }
                }
            },
        )
    }

    private fun createJobs(deployment: DeploymentEntity) {
        logger.info { "creating jobs for ${deployment.logText()}" }

        if (deployment.deletionRequested != null) {
            jobManager.createAndScheduleJob(deployment, DeploymentDestroyJob::class.java, deploymentsConfiguration.diffCheckInterval)
            return
        }

        jobManager.createAndScheduleJob(deployment, DeploymentDiffJob::class.java, deploymentsConfiguration.diffCheckInterval)

        if (serviceManagerRegistry.byType(deployment.service.type)?.supportsHealthCheck == true) {
            jobManager.createAndScheduleJob(
                deployment,
                DeploymentHealthCheckJob::class.java,
                deploymentsConfiguration.healthCheckInterval,
            )
        }
    }

    fun scheduleApplies(server: ServerId) {
        deploymentsRepository.activeDeployments(server, adminPermissions()).forEach {
            logger.info { "scheduling apply for ${it.logText()}" }
            jobManager.scheduleOneShot(it, DeploymentApplyJob::class.java)
        }
    }

    fun deploymentsToDestroy(server: ServerId) = deploymentsRepository.deploymentsToDestroy(server, adminPermissions())

    fun lastProvisionerRunSuccessful(deploymentResourceId: DeploymentResourceId): Boolean? =
        ansibleEventsService.lastRunSuccessful(deploymentResourceId)

    fun createResourceGroup(deployment: DeploymentEntity): ResourceGroup {
        val manager =
            serviceManagerRegistry.byType(deployment.service.type)
                ?: throw IllegalStateException("no manager for service type '${deployment.service.type}'")

        return manager.createResourceGroup(deployment)
    }

    fun deletionHold(deployment: DeploymentEntity): DeletionDecision {
        val manager =
            serviceManagerRegistry.byType(deployment.service.type)
                ?: throw IllegalStateException("no manager for service type '${deployment.service.type}'")

        return manager.deletionHold(deployment)
    }

    fun credentials(deployment: DeploymentEntity): List<ProviderCredentials> = providerCredentialsService.forDeployment(deployment)

    fun ansibleTarget(deployment: DeploymentEntity): AnsibleTarget? {
        val server = deployment.server ?: return null
        val token =
            serverService.apiToken(server.id)
                ?: throw IllegalStateException("server '${server.name.name}' has no api secret to report ansible events with")

        return AnsibleTarget(deployment.resourceId, token)
    }
}
