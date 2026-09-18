package de.solidblocks.cloud.controller.jobs

import de.solidblocks.base.entities.DeletableEntity
import de.solidblocks.base.entities.Entity
import de.solidblocks.cloud.backend.status.EntityStatusService
import de.solidblocks.cloud.model.deployments.DeploymentStatus
import de.solidblocks.cloud.model.deployments.DeploymentsRepository
import de.solidblocks.cloud.model.environments.EnvironmentStatus
import de.solidblocks.cloud.model.environments.EnvironmentsRepository
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.servers.EnvironmentServersRepository
import de.solidblocks.cloud.model.servers.ServerStatus
import de.solidblocks.cloud.model.status.EntityStatusValue
import de.solidblocks.cloud.model.status.HasEntityStatus
import de.solidblocks.cloud.model.tenants.TenantStatus
import de.solidblocks.cloud.model.tenants.TenantsRepository
import de.solidblocks.core.utils.isOpenApiProfile
import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.annotation.PostConstruct
import org.springframework.core.env.Environment
import org.springframework.stereotype.Component

/**
 * On boot, sets every entity that a run left at `working` to `pending`.
 *
 * An apply records `working` while it runs. A controller that stops during the run leaves that
 * status, and the one-shot apply job is gone after the restart, because quartz keeps its jobs in
 * memory. The diff job does not run on `working`, so without this reset the entity waits until
 * [BaseEntityStatusJob] finds the row abandoned, a full `lockDuration` later.
 *
 * `pending`, not the ok status: the apply did not finish. A diff that reads `pending` and still
 * finds changes schedules the apply on its first tick. An ok status would also satisfy the first
 * rollout gate `EntityStatusService.wasEver(deployment, idle)`.
 *
 * Only active entities without a delete request. The destroy job runs on every status, thus it
 * takes a deleting entity back anyway. A takeout has a sweep of its own for a stale run.
 *
 * Assumes one controller instance, as the shedlock wipe in [JobManager.cleanupEphemeralData]
 * does: no run continues after a boot. Runs in `@PostConstruct`, and quartz starts only after the
 * context refresh, thus no run of this process is in flight yet.
 */
@Component
class InterruptedRunReset(
    private val tenantsRepository: TenantsRepository,
    private val environmentsRepository: EnvironmentsRepository,
    private val environmentServersRepository: EnvironmentServersRepository,
    private val deploymentsRepository: DeploymentsRepository,
    private val entityStatusService: EntityStatusService,
    private val environment: Environment,
) {
    private val logger = KotlinLogging.logger {}

    @PostConstruct
    fun resetInterruptedRuns() {
        // The openapi profile boots without a database.
        if (environment.isOpenApiProfile()) {
            return
        }

        reset("tenant", tenantsRepository.listActive(adminPermissions()), TenantStatus.working, TenantStatus.pending)
        reset(
            "environment",
            environmentsRepository.listActive(adminPermissions()),
            EnvironmentStatus.working,
            EnvironmentStatus.pending,
        )
        reset("server", environmentServersRepository.listActive(adminPermissions()), ServerStatus.working, ServerStatus.pending)
        reset(
            "deployment",
            deploymentsRepository.activeDeployments(adminPermissions()),
            DeploymentStatus.working,
            DeploymentStatus.pending,
        )
    }

    private fun <E, S> reset(
        label: String,
        entities: List<E>,
        working: S,
        pending: S,
    ) where E : Entity<*>, E : HasEntityStatus<S>, E : DeletableEntity, S : Enum<S>, S : EntityStatusValue {
        val candidates = entities.filter { it.isActive && !it.isDeleting }
        val latest = entityStatusService.latest(candidates)
        val interrupted = candidates.filter { latest[it.id.uuid]?.status == working }

        if (interrupted.isEmpty()) {
            return
        }

        logger.info {
            "resetting ${interrupted.size} $label(s) from '$working' to '$pending', their runs ended with the last controller stop"
        }
        interrupted.forEach {
            entityStatusService.resetStatus(
                it,
                pending,
                "${it.logText()} was '$working' when the controller stopped, its status is reset to '$pending'",
            )
        }
    }
}
