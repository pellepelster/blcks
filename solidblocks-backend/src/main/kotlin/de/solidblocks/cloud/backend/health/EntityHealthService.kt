package de.solidblocks.cloud.backend.health

import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.model.entities.Entity
import de.solidblocks.cloud.model.entities.EntityId
import de.solidblocks.cloud.model.status.EntityHealthRepository
import de.solidblocks.cloud.model.status.EntityHealthStatus
import de.solidblocks.cloud.backend.utils.isOpenApiProfile
import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.annotation.PostConstruct
import org.springframework.core.env.Environment
import org.springframework.stereotype.Component
import java.util.*

@Component
class EntityHealthService(
    val repository: EntityHealthRepository,
    val activityLog: ActivityLogService,
    private val environment: Environment,
) {

    private val logger = KotlinLogging.logger {}

    /*
    fun history(id: EntityId, window: Int) = repository.list(id, window).reversed().let {
        if (it.size < window) {
            (1..window - it.size).map {
                HealthEntity(
                    HealthId(UUID.randomUUID()),
                    id.uuid,
                    EntityHealthStatus.unknown,
                    Instant.MIN
                )
            } + it
        } else {
            it
        }
    }
*/

    fun latest(id: EntityId) = latest(id.uuid)

    fun latest(entity: Entity<*>) = latest(entity.id)

    fun latest(id: UUID) = repository.latestWithDefault(id)

    fun updateStatus(id: EntityId, status: EntityHealthStatus) = repository.updateStatus(id, status)

    fun updateStatus(entity: Entity<*>, health: EntityHealthStatus) = updateStatus(entity.id, health)

    /*
    fun runHealthChecks(entity: DeploymentEntity) =
        servicesRegistry.getService(entity.service.type)?.healthChecks(entity)?.let {
            runHealthChecks(entity, it)
        } ?: EntityHealthStatus.unknown

    fun runHealthChecks(entity: DeploymentEntity, healthChecks: List<HealthCheck>) =
        healthChecks
            .map {
                it.check(
                    endpointsService.endpoints(entity.id),
                    ProvisionerContext(entity)
                )
            }.summarize()

    fun List<EntityHealthStatus>.summarize() = if (this.all { it == EntityHealthStatus.healthy }) {
        EntityHealthStatus.healthy
    } else if (this.all { it == EntityHealthStatus.unhealthy }) {
        EntityHealthStatus.unhealthy
    } else {
        EntityHealthStatus.unknown
    }

    @PostConstruct
    fun cleanupEphemeralData() {
        if (environment.isOpenApiProfile()) {
            return
        }

        logger.info { "cleaning up all status information" }
        repository.cleanupEphemeralData()
    }

    fun waitForHealthChecks(
        healthChecks: List<HealthCheck>,
        context: ProvisionerContext,
        resource: IInfrastructureResource<*, *>? = null,
        waiter: Waiter? = null,
    ): EntityHealthStatus {
        if (healthChecks.isEmpty()) {
            return EntityHealthStatus.healthy
        }

        return healthChecks.map {
            waitForHealthCheck(it, context, resource, waiter)
        }.summarize()
    }

    private fun waitForHealthCheck(
        healthCheck: HealthCheck,
        context: ProvisionerContext,
        resource: IInfrastructureResource<*, *>?,
        waiter: Waiter? = null
    ): EntityHealthStatus {

        if (healthCheck is LoggingHealthCheck) {
            activityLog.log(context.entity, ActivityLogSeverity.info, healthCheck.message())
        }

        val result = (waiter ?: Waiter.defaultWaiter()).waitForConditionWithResult {
            val status = healthCheck.check(
                endpointsService.endpoints(context.entity.id, resource?.name),
                context
            )

            Waiter.WaitResult(status, status == EntityHealthStatus.healthy)
        }

        if (healthCheck is LoggingHealthCheck) {
            when (result.result) {
                EntityHealthStatus.healthy -> activityLog.log(
                    context.entity,
                    ActivityLogSeverity.info,
                    healthCheck.messageSuccess()
                )

                EntityHealthStatus.unhealthy ->
                    activityLog.log(context.entity, ActivityLogSeverity.error, healthCheck.messageFailure())

                EntityHealthStatus.unknown ->
                    activityLog.log(context.entity, ActivityLogSeverity.warning, healthCheck.messageFailure())
            }
        }

        return result.result
    }*/
}