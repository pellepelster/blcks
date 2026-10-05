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
