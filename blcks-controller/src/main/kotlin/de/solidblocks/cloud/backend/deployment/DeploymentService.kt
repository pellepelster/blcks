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
import de.solidblocks.cloud.controller.jobs.BaseEntityJob
import de.solidblocks.cloud.controller.jobs.DeletionDecision
import de.solidblocks.cloud.controller.jobs.JobManager
import de.solidblocks.cloud.controller.providers.ProviderCredentialsService
import de.solidblocks.cloud.controller.provisioner.AnsibleTarget
import de.solidblocks.cloud.controller.provisioner.ProviderCredentials
import de.solidblocks.cloud.controller.service.ServiceManager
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

/**
 * A deployment targets a service at one of its configuration versions into an environment, and
 * runs on the servers the service/environment pair is placed on.
 *
 * The pair ([de.solidblocks.cloud.model.serviceenvironments.ServiceEnvironmentEntity]) is made by
 * its first deployment and owns what outlives one deployment: the placement, and the secrets the
 * service's clients hold. A redeployment finds them rather than making new ones.
 *
 * The placement lives there and nowhere else. The first deployment that needs a server creates it
 * and fills a slot of the pair; every later one reads the placement and writes one deployment
 * instance per slot. So a redeployment returns to the servers the pair has.
 *
 * An undeploy ends that: the delete takes the machines with it, and leaves the slots vacant. The
 * deployment after it names a server type again and brings a machine of its own, which takes the
 * vacant slot over - so the service is deployed the way it was the first time, and the wireguard
 * identity the pair's connect devices trust stays with the slot.
 *
 * A pair fills one slot today, so a deployment has one instance. The schema holds more.
 *
 * The version is all a deployment says about the service: settings and artifact both live in that
 * version's configuration document.
 */
@Service
class DeploymentService(
    private val deploymentsRepository: DeploymentsRepository,
    private val serviceService: ServiceService,
    // lazy: PagesService is in the registry and depends on this service - a cycle if eager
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
        /**
         * The request field every server decision is reported against, from the service that owns
         * it, so a refusal here and one in `ServerService.create` name the same attribute.
         */
        private const val SERVER_TYPE_FIELD = ServerService.SERVER_TYPE_FIELD
        private const val VERSION_FIELD = "version"
    }

    fun list(permissions: ResourcePermissions): List<DeploymentEntity> = deploymentsRepository.list(permissions)

    /**
     * One page of the tenant's deployments, newest first.
     *
     * [activeOnly] keeps what each service runs now and leaves out the superseded and the deleted.
     * The filter belongs here rather than in the reader: a page of rows that the reader then throws
     * away is a page that can come back empty while there is still something to show.
     */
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

    /** Every deployment the service ever had, superseded ones included. */
    fun list(
        service: ServiceId,
        permissions: ResourcePermissions,
    ): List<DeploymentEntity> = deploymentsRepository.list(service, permissions)

    /**
     * Every deployment that has not been superseded: what each service runs now. Call it once and
     * index the result rather than looking up per service.
     */
    fun listActive(permissions: ResourcePermissions): List<DeploymentEntity> = deploymentsRepository.activeDeployments(permissions)

    /**
     * The service's active deployments, by the name of the environment each runs in; the order the
     * repository fixes, so a caller that pages them is handed one it can rely on.
     */
    fun listActiveByEnvironmentName(
        service: ServiceId,
        permissions: ResourcePermissions,
    ): List<DeploymentEntity> = deploymentsRepository.activeDeploymentsByEnvironmentName(service, permissions)

    /** The service's non-superseded deployments; empty while it has never been deployed. */
    fun listActive(
        service: ServiceId,
        permissions: ResourcePermissions,
    ): List<DeploymentEntity> = deploymentsRepository.activeDeployments(service, permissions)

    /** Every deployment the tenant runs now, whatever service it belongs to. One read for a list. */
    fun listActive(
        tenant: TenantId,
        permissions: ResourcePermissions,
    ): List<DeploymentEntity> = deploymentsRepository.activeDeployments(tenant, permissions)

    /**
     * Every deployment the environment runs now, whatever service it belongs to. One read for a
     * list, which is what an environment's view groups by the machine each deployment sits on.
     */
    fun listActive(
        environment: EnvironmentId,
        permissions: ResourcePermissions,
    ): List<DeploymentEntity> = deploymentsRepository.activeDeployments(environment, permissions)

    fun get(
        id: DeploymentId,
        permissions: ResourcePermissions,
    ): DeploymentEntity? = deploymentsRepository.get(id, permissions)

    /**
     * The service/environment pair, or null while the service was never deployed into the
     * environment. Ask here rather than the repository; this service owns the row.
     */
    fun serviceEnvironment(
        service: ServiceId,
        environment: EnvironmentId,
        permissions: ResourcePermissions,
    ): ServiceEnvironmentEntity? = serviceEnvironmentsRepository.get(service, environment, permissions)

    /** The deployment by its resource id; null when [permissions] cannot see it. */
    fun get(
        id: DeploymentResourceId,
        permissions: ResourcePermissions,
    ): DeploymentEntity? = deploymentsRepository.get(id, permissions)

    /**
     * Deploys the service into the environment at [version], or at the service's current version.
     * Versions are dense - 0 at creation, plus one per saved update - so the service row is enough
     * to validate against; the composite foreign key is the backstop.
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

        // It decides the provider, so an unknown one is refused before anything is created.
        val resolvedServerType =
            serverType?.let {
                serverTypeService.get(it, permissions)
                    ?: throw ValidationErrorsException(
                        listOf(ErrorMessage(ErrorCodes.INVALID_VALUE, SERVER_TYPE_FIELD, "unknown server type")),
                    )
            }

        // Redeploying what already runs would supersede a healthy deployment and reprovision its
        // server, to arrive where the environment already is.
        deploymentsRepository.activeDeployment(environment, service, permissions)?.let {
            // Superseding it would strand the delete request on a row nothing reconciles. The
            // repository holds this against a race.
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

        // The manager is what a deployment runs through: it validates, mints the secrets and
        // states the resources. Without one the deployment would be created and then fail on every
        // tick of its apply, so the type is refused here, the way service creation refuses it.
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

        // The type says whether a deployment runs on a server; the pair says whether one is still
        // needed, because the server is pinned there.
        val requiresServer = manager.requiresServer

        // The pair as it is now, before this deployment makes it. Its placement is what says
        // whether a server is still to be brought.
        val pair = serviceEnvironmentsRepository.get(service, environment, permissions)

        // An undeploy takes the machine with it, and the pair keeps its slot until the machine is
        // gone. Deploying meanwhile would land on a machine that is being destroyed, so the tenant
        // waits for it; the next deployment then brings a machine of its own.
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
                                "'${environmentEntity.name.name}' is still being destroyed; deploy again once it is gone",
                        ),
                    ),
                )
            }

        // Where this deployment lands, answered before anything is made, so a refusal costs no
        // server.
        val placement =
            DeploymentPlacement(
                environmentEntity,
                provider(pair, requiresServer, resolvedServerType, permissions),
            )

        // The manager states what the service needs, and the pinned version has to satisfy it.
        manager.validateOnDeploy(entity, configuration, placement).throwIfInvalid()

        // The pair before the server: the wireguard identity is scoped to the pair.
        val serviceEnvironment = serviceEnvironmentsRepository.create(service, environment, permissions)

        // The pair's server, kept over every deployment of the pair; null while it has none.
        val pinnedServer = serviceEnvironment.server
        val pinned = pinnedServer != null

        val server =
            when {
                // A server for a type that uses shared infrastructure would be billed and unused.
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

                // A service stays on the machine it has, so a redeployment brings none: the machine
                // is only chosen while the pair has no machine at all.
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

                // Without one the deployment would provision nothing and report success.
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

        // Mints what the deployment needs and the pair keeps. Before the deployment row, so a
        // failure here leaves none behind.
        manager.beforeDeploy(serviceEnvironment, configuration, permissions)

        val deployment = deploymentsRepository.create(service, environment, permissions, effectiveVersion)

        // Beside the pinned configuration version, the generation each of the pair's secrets is
        // at now. Readers use these, so a rotation does not change what this deployment runs with.
        deploymentSecretService.pin(deployment.id, serviceEnvironment.id, manager.secrets(serviceEnvironment, configuration))
        activityLogService.log(
            deployment,
            ActivityLogSeverity.info,
            "deployment created for service '${deployment.service.name.name}' " +
                "(version ${deployment.version}) in ${deployment.environment.logText()}",
        )

        // The jobs follow the pair, not one deployment: the superseded deployment hands them
        // over, so one diff job runs per pair, always on the latest deployment. A handover only
        // happens once the old jobs stopped; otherwise the create is rolled back and the caller
        // retries, leaving the old jobs to keep reconciling the deployment that stays active.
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
        // The recurring diff carries a phase of its own, so the first diff of a new deployment is
        // asked for here rather than waited for; see JobManager.createAndScheduleJob.
        jobManager.scheduleOneShot(deployment, DeploymentDiffJob::class.java)

        return deployment
    }

    /**
     * Records the request to delete the deployment and answers the row as it is now. Null when
     * [permissions] cannot see it. Asking twice is not an error; the request stands.
     *
     * Once recorded, the diff, apply and health check jobs are stopped and [DeploymentDestroyJob]
     * takes their place. The stop is best effort: a run that outlives it removes itself (see
     * [BaseEntityJob.isDone]), and the destroy takes the apply's lock so the two never run
     * together. The request is committed first, so a failed stop cannot lose it.
     */
    fun requestDeletion(
        id: DeploymentId,
        permissions: ResourcePermissions,
        ignoreLinks: Boolean = false,
    ): DeploymentEntity? {
        val deployment = deploymentsRepository.get(id, permissions) ?: return null

        when (val result = deploymentsRepository.requestDeletion(id, permissions, ignoreLinks = ignoreLinks)) {
            DeploymentDeletionResult.NotFound -> return null
            DeploymentDeletionResult.NotActive ->
                refuse(ErrorCodes.DEPLOYMENT_NOT_ACTIVE, "${deployment.logText()} is superseded or deleted, there is nothing to undeploy")
            DeploymentDeletionResult.TakeoutPending ->
                refuse(
                    ErrorCodes.TAKEOUT_PENDING,
                    "${deployment.logText()} has a takeout in progress; undeploy it once the export is finished",
                )
            is DeploymentDeletionResult.Linked ->
                refuse(
                    ErrorCodes.SERVICE_LINKED,
                    "service '${result.linkingService.name}' runs in ${deployment.environment.logText()} and links to " +
                        "'${deployment.service.name.name}', so it cannot be undeployed; undeploy or unlink that service first",
                )
            DeploymentDeletionResult.AlreadyRequested -> return deployment
            DeploymentDeletionResult.Requested -> {}
        }

        activityLogService.log(
            deployment,
            ActivityLogSeverity.warning,
            "delete requested for deployment of service '${deployment.service.name.name}' " +
                "in ${deployment.environment.logText()}",
        )

        startDestroy(deployment)

        return deploymentsRepository.get(id, permissions)
    }

    /**
     * Hands a deployment whose delete request is recorded from its diff, apply and health check
     * jobs to [DeploymentDestroyJob]. The request is written first, and in another transaction, so
     * a failed stop cannot lose it. The stop is best effort, with
     * [BaseEntityJob.isDone] as the backstop.
     */
    private fun startDestroy(deployment: DeploymentEntity) {
        if (!jobManager.stopAndDeleteAllJobsForEntity(deployment)) {
            logger.warn { "a job of ${deployment.logText()} outlived the stop, it removes itself on its next run" }
        }
        jobManager.createAndScheduleJobNow(deployment, DeploymentDestroyJob::class.java, deploymentsConfiguration.diffCheckInterval)
    }

    override val what = "deployments"

    override val stage = TenantDeletionStages.DEPLOYMENTS

    /**
     * Asks for the undeploy of every deployment the tenant still runs, for the tenant delete.
     *
     * The links of the tenant are ignored, because every service that reads them goes as well (see
     * [DeploymentsRepository.requestDeletion]). A deployment a takeout still holds back is left for
     * the next run of the tenant's destroy job; the takeout stage goes first, so that is the
     * takeout an export started after the tenant delete was asked for.
     */
    override fun requestDeletion(tenant: TenantDeletionTarget): Int =
        deploymentsRepository
            .activeDeployments(tenant.id, adminPermissions())
            .filter { it.deletionRequested == null }
            .count { deployment ->
                runCatching { requestDeletion(deployment.id, adminPermissions(), ignoreLinks = true) != null }
                    .onFailure { logger.info { "no delete requested for ${deployment.logText()}: ${it.message}" } }
                    .getOrDefault(false)
            }

    /** Done once no deployment of the tenant is active; a deleted one keeps its row as history. */
    override fun isDeleted(tenant: TenantDeletionTarget) = deploymentsRepository.activeDeployments(tenant.id, adminPermissions()).isEmpty()

    /**
     * Records that the delete went through and starts the destroy of the machines it leaves
     * behind. Called by [DeploymentDestroyJob] when every resource it could remove is gone.
     * [skipped] names what stays behind, so the log does not report a clean removal that was not
     * one. The destroy job then removes itself.
     *
     * A machine is made for a deployment and named after it, so a service deleted from an
     * environment leaves none behind to pay for. Only the slots stay: each waits for the machine
     * the next deployment brings, and keeps the wireguard identity the connect devices trust. So a
     * deployment after a delete asks for a server type again, like the first one did.
     *
     * The repository records the delete request on every machine this deployment leaves without
     * one, in the transaction that closes the deployment, so a create cannot read the pair between
     * the two and land a rollout on a machine that is about to go. A machine another deployment
     * still runs on is not among them, and is left alone.
     *
     * Each of them is then handed to its own [de.solidblocks.cloud.backend.server.ServerDestroyJob].
     * That happens outside the transaction, and reaches into the machine's job group rather than
     * the deployment's own, so the destroy job that called this does not wait for itself.
     */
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
            "deployment of service '${deployment.service.name.name}' deleted from ${deployment.environment.logText()}",
        )

        completion.servers.forEach { server ->
            serverService.get(server, adminPermissions())?.let {
                activityLogService.log(
                    it.server,
                    ActivityLogSeverity.warning,
                    "delete requested for ${it.server.logText()}, the last service deployed on it was undeployed",
                )
            }

            serverService.startDestroy(server)
        }
    }

    private fun refuse(
        code: ErrorCodes,
        message: String,
    ): Nothing = throw ValidationErrorsException(listOf(ErrorMessage(code, "", message)))

    /**
     * The provider of the server a deployment will run on, or null when it runs on none.
     *
     * A pair keeps the server its first deployment chose, so a redeploy reads the provider from
     * that server whatever the request names; a deployment that brings a machine - the first of the
     * pair, or the first after an undeploy destroyed the machine it had - reads it from the
     * requested server type. Neither branch makes anything.
     *
     * Null means no server: a type on shared infrastructure, or a first deployment that named no
     * server type, which the decision below refuses.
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
     * Only active deployments get their jobs back after a restart; the unique index over the
     * active row makes that one job per service and environment. A deployment with a delete
     * request is still active and gets the destroy job instead; see [createJobs].
     */
    @PostConstruct
    fun createJobs() =
        jobManager.createJobsForExisting(
            "deployment",
            { deploymentsRepository.activeDeployments(adminPermissions()) },
            ::createJobs,
        )

    /**
     * Gives [previous] its jobs back if this transaction does not commit.
     *
     * The drain above is synchronous and takes effect at once, while the jobs of the deployment
     * that supersedes it are only scheduled after the commit. Between the two the transaction can
     * still be rolled back - by a failed commit, or by an outer transaction this one joined - and
     * the superseded deployment is then the active one again, with no job left to reconcile it.
     * Nothing would notice until the next restart, where `createJobs` runs over what exists.
     *
     * `afterCompletion`, not `afterCommit`: this has to run when there was no commit. It is the
     * same work `createJobs` does for a deployment that is active after a restart, so a delete
     * request the row already carries gets the destroy job rather than the diff.
     *
     * A failure here is logged and nothing else: the rollback has happened, and there is no caller
     * left to report to.
     */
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

        // While it is being deleted, a diff would put back what the destroy removes.
        if (deployment.deletionRequested != null) {
            jobManager.createAndScheduleJob(deployment, DeploymentDestroyJob::class.java, deploymentsConfiguration.diffCheckInterval)
            return
        }

        jobManager.createAndScheduleJob(deployment, DeploymentDiffJob::class.java, deploymentsConfiguration.diffCheckInterval)

        // Only for a type that can answer: otherwise the job records `unknown` every few seconds,
        // at the faster failed interval.
        if (serviceManagerRegistry.byType(deployment.service.type)?.supportsHealthCheck == true) {
            jobManager.createAndScheduleJob(
                deployment,
                DeploymentHealthCheckJob::class.java,
                deploymentsConfiguration.healthCheckInterval,
            )
        }
    }

    /**
     * Applies every active deployment on [server] now. Called when the server's own apply
     * succeeds. The apply job re-diffs and re-checks the parent gate, so a deployment with
     * nothing to do stays untouched.
     */
    fun scheduleApplies(server: ServerId) {
        deploymentsRepository.activeDeployments(server, adminPermissions()).forEach {
            logger.info { "scheduling apply for ${it.logText()}" }
            jobManager.scheduleOneShot(it, DeploymentApplyJob::class.java)
        }
    }

    /**
     * The deployments on [server] a destroy job is still taking down. [DeploymentDestroyJob] locks
     * on the machine, so the server's own diff and apply skip their fires while this is not empty; see
     * [de.solidblocks.cloud.backend.server.ServerDiffJob].
     */
    fun deploymentsToDestroy(server: ServerId) = deploymentsRepository.deploymentsToDestroy(server, adminPermissions())

    /**
     * Whether the last provisioning run of the deployment went through, judged by its ansible
     * events. Null when none was recorded.
     */
    fun lastProvisionerRunSuccessful(deploymentResourceId: DeploymentResourceId): Boolean? =
        ansibleEventsService.lastRunSuccessful(deploymentResourceId)

    /**
     * What the deployment provisions, as the manager of its service type states it. A manager gets
     * the deployment and nothing else: it carries the service reference, and reading the entity
     * back inside a manager would make the registry's members depend on this service.
     */
    fun createResourceGroup(deployment: DeploymentEntity): ResourceGroup {
        val manager =
            serviceManagerRegistry.byType(deployment.service.type)
                ?: throw IllegalStateException("no manager for service type '${deployment.service.type}'")

        return manager.createResourceGroup(deployment)
    }

    /**
     * Whether [deployment] may be marked deleted after its resources went, as its type's manager
     * sees it; see [ServiceManager.deletionHold].
     */
    fun deletionHold(deployment: DeploymentEntity): DeletionDecision {
        val manager =
            serviceManagerRegistry.byType(deployment.service.type)
                ?: throw IllegalStateException("no manager for service type '${deployment.service.type}'")

        return manager.deletionHold(deployment)
    }

    /**
     * The secrets a provisioning run of [deployment] needs; see
     * [ProviderCredentialsService.forDeployment]. Here, not in the jobs, so [DeploymentDiffJob]
     * and [DeploymentApplyJob] resolve the same ones.
     */
    fun credentials(deployment: DeploymentEntity): List<ProviderCredentials> = providerCredentialsService.forDeployment(deployment)

    /**
     * Where a provisioning run of [deployment] reports its ansible events. The events authenticate
     * as the target server, so a deployment without one gets no target. Shared by
     * [DeploymentDiffJob] and [DeploymentApplyJob], like [credentials].
     */
    fun ansibleTarget(deployment: DeploymentEntity): AnsibleTarget? {
        val server = deployment.server ?: return null
        val token =
            serverService.apiSecret(server.id, adminPermissions())
                ?: throw IllegalStateException("server '${server.name.name}' has no api secret to report ansible events with")

        return AnsibleTarget(deployment.resourceId, token)
    }
}
