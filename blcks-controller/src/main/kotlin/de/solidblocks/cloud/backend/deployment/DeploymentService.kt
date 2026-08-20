package de.solidblocks.cloud.backend.deployment

import de.solidblocks.base.entities.DeploymentId
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.logText
import de.solidblocks.cloud.api.resources.ResourceGroup
import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.backend.jobs.JobManager
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.backend.service.ServiceService
import de.solidblocks.cloud.model.ModelConstants.deploymentResourceId
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.deployments.DeploymentsRepository
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.annotation.PostConstruct
import org.springframework.stereotype.Service

/**
 * A deployment targets a service at one of its configuration versions into an environment; servers
 * attach to a deployment from the server side.
 *
 * The version is the whole of what a deployment says about the service: the settings and the
 * artifact both live in that version's configuration document, so there is nothing else to
 * reference.
 */
@Service
class DeploymentService(
    private val deploymentsRepository: DeploymentsRepository,
    private val serviceService: ServiceService,
    private val environmentService: EnvironmentService,
    private val activityLogService: ActivityLogService,
    private val jobManager: JobManager,
) {
    private val logger = KotlinLogging.logger {}

    fun list(permissions: ResourcePermissions): List<DeploymentEntity> = deploymentsRepository.list(permissions)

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

    fun get(
        id: DeploymentId,
        permissions: ResourcePermissions,
    ): DeploymentEntity? = deploymentsRepository.get(id, permissions)

    /**
     * Deploys the service into the environment, pinned to [version] - or, when none is given, to
     * the service's current version. Versions are dense (a service is born at 0 and each saved
     * update bumps by one), so validating against the service row suffices; the composite foreign
     * key on the deployments table is the backstop.
     */
    fun create(
        service: ServiceId,
        environment: EnvironmentId,
        version: Int?,
        permissions: ResourcePermissions,
    ): DeploymentEntity {
        val entity =
            serviceService.get(service, permissions)
                ?: throw IllegalArgumentException("unknown service '${service.uuid}'")

        environmentService.get(environment, permissions)
            ?: throw IllegalArgumentException("unknown environment '${environment.uuid}'")

        val effectiveVersion =
            if (version != null) {
                if (version !in 0..entity.version) {
                    throw IllegalArgumentException("service '${service.uuid}' has no configuration version '$version'")
                }
                version
            } else {
                entity.version
            }

        val deployment = deploymentsRepository.create(service, environment, permissions, effectiveVersion)
        activityLogService.log(
            deployment,
            ActivityLogSeverity.info,
            "created deployment for service '${deployment.service.name.name}' version ${deployment.version} in environment ${deployment.environment.name}",
        )

        // The jobs follow the service/environment pair, not the single deployment: the deployment
        // this one supersedes hands them over, so exactly one diff job runs per pair and always on
        // the latest deployment.
        deploymentsRepository.previousDeployment(deployment.id, permissions)?.let {
            jobManager.stopAndDeleteAllJobsForEntity(it)
        }
        createJobs(deployment)

        return deployment
    }

    /**
     * Only the active deployments get their jobs back after a restart - a superseded one is
     * history, and the unique index over the active row makes this one job per service and
     * environment.
     */
    @PostConstruct
    fun createJobs() =
        jobManager.createJobsForExisting("deployment", { deploymentsRepository.activeDeployments(adminPermissions()) }, ::createJobs)

    private fun createJobs(deployment: DeploymentEntity) {
        logger.info { "creating jobs for ${deployment.logText()}" }
        jobManager.createAndScheduleDiffJob(deployment, DeploymentDiffJob::class.java)
    }

    /**
     * The resources a deployment provisions. Empty for now - what a service runs on its servers is
     * not provisioned from here yet - so the diff reports the deployment as up to date; filling
     * this in is what turns [DeploymentDiffJob] into a real reconcile.
     */
    fun createResourceGroup(deployment: DeploymentEntity) = ResourceGroup("deployment-${deploymentResourceId(deployment)}")
}
