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
import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.annotation.PostConstruct
import org.springframework.context.annotation.Lazy
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/**
 * A deployment targets a service at one of its configuration versions into an environment, and runs
 * on the machines that environment's copy of the service is placed on.
 *
 * The pair is a row of its own
 * ([de.solidblocks.cloud.model.serviceenvironments.ServiceEnvironmentEntity]), created here by its
 * first deployment. It owns what outlives a single rollout - the placement, and the secrets the
 * service's clients already hold - so a redeployment finds them rather than making new ones.
 *
 * The placement is held there and nowhere else. The first deployment that needs a machine creates
 * it and fills a slot of the pair; every later rollout reads the placement, and writes one
 * deployment instance for each slot to record which machine it ran on. So a service stays on its
 * machines in an environment even across a gap - taken down and put back, it returns to the ones it
 * had rather than being given others.
 *
 * A pair fills exactly one slot today, so a deployment has one instance. The schema holds more.
 *
 * The version is the whole of what a deployment says about the service: the settings and the
 * artifact both live in that version's configuration document, so there is nothing else to
 * reference.
 */
@Service
class DeploymentService(
    private val deploymentsRepository: DeploymentsRepository,
    private val serviceService: ServiceService,
    // lazy: the registry holds the managers, and PagesService is one of them and depends on
    // this service - eager injection would be a cycle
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
) {
    private val logger = KotlinLogging.logger {}

    companion object {
        /** The request field every server decision is reported against. */
        private const val SERVER_TYPE_FIELD = "serverType"
        private const val VERSION_FIELD = "version"
    }

    fun list(permissions: ResourcePermissions): List<DeploymentEntity> = deploymentsRepository.list(permissions)

    /** Every deployment the service ever had, superseded ones included. */
    fun list(
        service: ServiceId,
        permissions: ResourcePermissions,
    ): List<DeploymentEntity> = deploymentsRepository.list(service, permissions)

    /**
     * Every deployment that has not been superseded, i.e. the currently deployed state of
     * each service. Callers needing this for many services at once should use it once and
     * index the result rather than looking up per service.
     */
    fun listActive(permissions: ResourcePermissions): List<DeploymentEntity> = deploymentsRepository.activeDeployments(permissions)

    /** The service's non-superseded deployments; empty while it has never been deployed. */
    fun listActive(
        service: ServiceId,
        permissions: ResourcePermissions,
    ): List<DeploymentEntity> = deploymentsRepository.activeDeployments(service, permissions)

    /**
     * Every deployment the tenant currently runs, whatever service it belongs to. One read for a
     * caller that would otherwise look up a deployment per service of a list.
     */
    fun listActive(
        tenant: TenantId,
        permissions: ResourcePermissions,
    ): List<DeploymentEntity> = deploymentsRepository.activeDeployments(tenant, permissions)

    fun get(
        id: DeploymentId,
        permissions: ResourcePermissions,
    ): DeploymentEntity? = deploymentsRepository.get(id, permissions)

    /**
     * The service/environment pair, or null while the service has never been deployed into the
     * environment. The pair owns what outlives a rollout - the placement and the secrets - and this
     * service owns the row, so a caller that needs the pair asks here rather than for the
     * repository.
     */
    fun serviceEnvironment(
        service: ServiceId,
        environment: EnvironmentId,
        permissions: ResourcePermissions,
    ): ServiceEnvironmentEntity? = serviceEnvironmentsRepository.get(service, environment, permissions)

    /** The deployment by the id it is known by outside the database; null when [permissions] cannot see it. */
    fun get(
        id: DeploymentResourceId,
        permissions: ResourcePermissions,
    ): DeploymentEntity? = deploymentsRepository.get(id, permissions)

    /**
     * Deploys the service into the environment, pinned to [version] - or, when none is given, to
     * the service's current version. Versions are dense (a service is born at 0 and each saved
     * update bumps by one), so validating against the service row suffices; the composite foreign
     * key on the deployments table is the backstop.
     */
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

        // Resolved here rather than where the machine is made: it decides the provider the rollout
        // lands at, so an unknown one has to be refused before anything is created.
        val resolvedServerType =
            serverType?.let {
                serverTypeService.get(it, permissions)
                    ?: throw ValidationErrorsException(
                        listOf(ErrorMessage(ErrorCodes.INVALID_VALUE, SERVER_TYPE_FIELD, "unknown server type")),
                    )
            }

        // Redeploying what is already running would supersede a healthy deployment, drain its
        // jobs and reprovision the machine, all to arrive where the environment already is.
        deploymentsRepository.activeDeployment(environment, service, permissions)?.let {
            // Superseding it would strand the request on a row nothing reconciles, and the destroy
            // would never run; the repository holds this against a race.
            if (it.deletionRequested != null) {
                throw ValidationErrorsException(
                    listOf(
                        ErrorMessage(
                            ErrorCodes.DEPLOYMENT_UNDEPLOYING,
                            "",
                            "service '${entity.name.name}' is being undeployed from environment " +
                                "'${environmentEntity.name.name}'; deploy it again once the undeploy is complete",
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

        val manager = serviceManagerRegistry.byType(entity.type)
        val configuration = serviceService.getConfiguration(service, permissions, effectiveVersion).orEmpty()

        // Whether a deployment of this type runs on a machine at all is the type's own answer, and
        // the pair is what says whether it still needs one: the machine is pinned there, so a pair
        // that has one takes no other, whatever its deployments did since.
        val requiresServer = serviceManagerRegistry.capabilities(entity.type).requiresServer

        // Where this rollout lands, answered before anything is made, so a refusal on it costs no
        // machine. The pair is only read here; the create below is what makes it.
        val placement =
            DeploymentPlacement(
                environmentEntity,
                provider(
                    serviceEnvironmentsRepository.get(service, environment, permissions),
                    requiresServer,
                    resolvedServerType,
                    permissions,
                ),
            )

        // What the service needs before it can run is the manager's to state, and the version the
        // deployment would pin is what has to satisfy it - not whatever was configured since.
        manager?.validateOnDeploy(entity, configuration, placement)?.throwIfInvalid()

        // The pair before the machine: the machine's own wireguard identity is scoped to the pair,
        // so there has to be one to scope it to.
        val serviceEnvironment = serviceEnvironmentsRepository.create(service, environment, permissions)

        val pinned = serviceEnvironment.server != null

        val server =
            when {
                // A machine for a type that serves through shared infrastructure would be booted,
                // billed and never used, so it is refused rather than quietly created.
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

                serverType != null && pinned ->
                    throw ValidationErrorsException(
                        listOf(
                            ErrorMessage(
                                ErrorCodes.ALREADY_DEPLOYED,
                                SERVER_TYPE_FIELD,
                                "service '${entity.name.name}' already runs in environment '${environmentEntity.name.name}', " +
                                    "so it stays on the server it has",
                            ),
                        ),
                    )

                serverType != null ->
                    serverService
                        .createForDeployment(environmentEntity, entity, serverType, serviceEnvironment, permissions)
                        .server.id

                pinned -> null

                // Without one the deployment would provision nothing and report that it went
                // well, which is the one outcome nobody can see.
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

        // Mints what the rollout needs and the pair keeps. Before the deployment row, so a failure
        // here leaves no deployment behind, and inside this transaction either way.
        manager?.beforeDeploy(serviceEnvironment, configuration, permissions)

        val deployment = deploymentsRepository.create(service, environment, permissions, effectiveVersion)

        // What the rollout carries, beside the configuration version the row itself pins: the
        // generation each of the pair's secrets is at now. Everything that later reads what this
        // deployment runs reads these, so a rotation leaves it provisioning, probing and linking
        // with the secrets its machine was actually given.
        manager?.let {
            deploymentSecretService.pin(deployment.id, serviceEnvironment.id, it.secrets(serviceEnvironment, configuration))
        }
        activityLogService.log(
            deployment,
            ActivityLogSeverity.info,
            "deployment created for service '${deployment.service.name.name}' " +
                "(version ${deployment.version}) in ${deployment.environment.logText()}",
        )

        // The jobs follow the service/environment pair, not the single deployment: the deployment
        // this one supersedes hands them over, so exactly one diff job runs per pair and always on
        // the latest deployment. The handover only happens when the old jobs really stopped - a
        // run that outlives the drain would reconcile resources this deployment now owns, so the
        // create is rolled back instead and the caller retries. A failed drain leaves the old
        // jobs scheduled, so the deployment that stays active keeps being reconciled.
        deploymentsRepository.previousDeployment(deployment.id, permissions)?.let {
            if (!jobManager.stopAndDeleteAllJobsForEntity(it)) {
                throw DeploymentBusyException(
                    "a provisioning run of the deployment '${it.resourceId.id}' this would supersede is still in flight; retry once it finished",
                )
            }
        }
        createJobs(deployment)

        return deployment
    }

    /**
     * Records the tenant's request to delete the deployment, and answers the row as it is now.
     * Null when [permissions] cannot see it. Each refusal of the repository is its own error;
     * asking twice is not one - the request stands, and the reader is told so by the row it gets
     * back.
     *
     * Once recorded, the deployment changes hands: its diff, apply and health check jobs are
     * stopped and [DeploymentDestroyJob] is scheduled in their place. The stop is best effort - a
     * run that outlives the drain is left to retire itself on its next fire (see
     * [DeploymentDiffJob.isRetired]), and the destroy takes the apply's lock so the two never run
     * beside each other on one machine. The request is committed before any of this, so a failed
     * stop cannot lose it.
     */
    fun requestDeletion(
        id: DeploymentId,
        permissions: ResourcePermissions,
    ): DeploymentEntity? {
        val deployment = deploymentsRepository.get(id, permissions) ?: return null

        when (deploymentsRepository.requestDeletion(id, permissions)) {
            DeploymentDeletionResult.NotFound -> return null
            DeploymentDeletionResult.NotActive ->
                refuse(ErrorCodes.DEPLOYMENT_NOT_ACTIVE, "${deployment.logText()} is superseded or deleted, there is nothing to undeploy")
            DeploymentDeletionResult.TakeoutPending ->
                refuse(
                    ErrorCodes.TAKEOUT_PENDING,
                    "${deployment.logText()} has a takeout in progress; undeploy it once the export is finished",
                )
            DeploymentDeletionResult.Linked ->
                refuse(ErrorCodes.SERVICE_LINKED, "another service links to '${deployment.service.name.name}', so it cannot be undeployed")
            DeploymentDeletionResult.AlreadyRequested -> return deployment
            DeploymentDeletionResult.Requested -> {}
        }

        activityLogService.log(
            deployment,
            ActivityLogSeverity.warning,
            "delete requested for deployment of service '${deployment.service.name.name}' " +
                "in ${deployment.environment.logText()}",
        )

        if (!jobManager.stopAndDeleteAllJobsForEntity(deployment)) {
            logger.warn { "a job of ${deployment.logText()} outlived the stop, it retires itself on its next run" }
        }
        jobManager.createAndScheduleJob(deployment, DeploymentDestroyJob::class.java, deploymentsConfiguration.diffCheckInterval)

        return deploymentsRepository.get(id, permissions)
    }

    /**
     * Records that the delete went through: called by [DeploymentDestroyJob] once every resource
     * it could remove is gone. [skipped] names what it could not remove - a resource of a type no
     * provisioner takes down - so the log says what stays behind rather than reporting a clean
     * removal that was not one. The deployment is history from here on, and the destroy job
     * retires itself on its next fire.
     */
    fun markDeleted(
        deployment: DeploymentEntity,
        skipped: List<BaseInfrastructureResource<*>>,
    ) {
        if (!deploymentsRepository.markDeleted(deployment.id)) {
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
            "deployment of service '${deployment.service.name.name}' deleted from ${deployment.environment.logText()}",
        )
    }

    private fun refuse(
        code: ErrorCodes,
        message: String,
    ): Nothing = throw ValidationErrorsException(listOf(ErrorMessage(code, "", message)))

    /**
     * The provider of the machine a rollout will run on, or null when it runs on none.
     *
     * A pair keeps the machine its first deployment chose, so a redeploy reads the provider from
     * that machine whatever the request names. Only a first deployment reads it from the server
     * type of the request. Neither branch makes anything, so the answer is there while a refusal
     * still costs nothing.
     *
     * Null is "no machine and so no provider": a type that runs on shared infrastructure, or a
     * first deployment that named no server type - which the machine decision below refuses on its
     * own.
     */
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

    /**
     * Only the active deployments get their jobs back after a restart - a superseded one is
     * history, and the unique index over the active row makes this one job per service and
     * environment. A deployment whose delete was asked for is still active, and gets the destroy
     * job back instead; see [createJobs].
     */
    @PostConstruct
    fun createJobs() =
        jobManager.createJobsForExisting(
            "deployment",
            { deploymentsRepository.activeDeployments(adminPermissions()) },
            ::createJobs,
        )

    private fun createJobs(deployment: DeploymentEntity) {
        logger.info { "creating jobs for ${deployment.logText()}" }

        // Being deleted is what the deployment does now: reconciling it would put back what the
        // destroy removes, and a health check of it would only record that it is going away.
        if (deployment.deletionRequested != null) {
            jobManager.createAndScheduleJob(deployment, DeploymentDestroyJob::class.java, deploymentsConfiguration.diffCheckInterval)
            return
        }

        jobManager.createAndScheduleJob(deployment, DeploymentDiffJob::class.java, deploymentsConfiguration.diffCheckInterval)

        // Only for a type that can answer: a health check job of a type without one would run
        // every few seconds to record that it knows nothing, and `unknown` runs at the faster
        // failed interval.
        if (serviceManagerRegistry.byType(deployment.service.type)?.supportsHealthCheck == true) {
            jobManager.createAndScheduleJob(
                deployment,
                DeploymentHealthCheckJob::class.java,
                deploymentsConfiguration.healthCheckInterval,
            )
        }
    }

    /**
     * Applies every active deployment on [server] now, without waiting for its next diff tick.
     * Called when the server's own apply succeeds; the apply job re-diffs and re-checks the
     * parent gate itself, so a deployment that has nothing to do or a server not yet healthy
     * stays untouched.
     */
    fun scheduleApplies(server: ServerId) {
        deploymentsRepository.activeDeployments(server, adminPermissions()).forEach {
            logger.info { "scheduling apply for ${it.logText()}" }
            jobManager.scheduleOneShot(it, DeploymentApplyJob::class.java)
        }
    }

    /**
     * Whether this deployment's most recent provisioning run went through, judged by the ansible
     * events it reported; null when none was ever recorded. Answered through the events service,
     * which owns the recorded runs - this is the deployment-side door to that question.
     */
    fun lastProvisionerRunSuccessful(deploymentResourceId: DeploymentResourceId): Boolean? =
        ansibleEventsService.lastRunSuccessful(deploymentResourceId)

    /**
     * What the deployment provisions, which is whatever the manager of its service type says a
     * deployment of that service needs. A manager gets the deployment and nothing else: it already
     * carries the service reference, and reading the entity back from inside a manager would make
     * the registry's own members depend on the service that owns the registry.
     */
    fun createResourceGroup(deployment: DeploymentEntity): ResourceGroup {
        val manager =
            serviceManagerRegistry.byType(deployment.service.type)
                ?: throw IllegalStateException("no manager for service type '${deployment.service.type}'")

        return manager.createResourceGroup(deployment)
    }

    /**
     * The credentials a provisioning run of [deployment] needs; see
     * [ProviderCredentialsService.forDeployment].
     *
     * Here rather than in the jobs: [DeploymentDiffJob] and [DeploymentApplyJob] provision the same
     * deployment and must resolve the same credentials, so they share one answer.
     */
    fun credentials(deployment: DeploymentEntity): List<ProviderCredentials> = providerCredentialsService.forDeployment(deployment)

    /**
     * Where a provisioning run of [deployment] reports its ansible events to. The events
     * authenticate as the target server, so a deployment with no server has nothing to report and
     * gets no target.
     *
     * Shared by [DeploymentDiffJob] and [DeploymentApplyJob], like [credentials].
     */
    fun ansibleTarget(deployment: DeploymentEntity): AnsibleTarget? {
        val server = deployment.server ?: return null
        val token =
            serverService.apiSecret(server.id, adminPermissions())
                ?: throw IllegalStateException("server '${server.name.name}' has no api secret to report ansible events with")

        return AnsibleTarget(deployment.resourceId, token)
    }
}
