package de.solidblocks.cloud.controller.service.model

import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.backend.model.NamedResourceReferenceResponse
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.deployments.DeploymentStatus
import de.solidblocks.cloud.model.status.StatusTone
import java.time.Duration
import java.time.Instant

/**
 * What a service is doing, environment by environment.
 *
 * A service entity carries a status and a health of its own, and neither says anything: the jobs
 * behind them report `ok` and `healthy` for every service whatever is running - see
 * `ServiceDiffJob` and `ServiceHealthCheckJob`. What a reader means by "is my service alright" is
 * what its deployments report, and a deployment is always of one environment, so that is what is
 * answered here. Nothing else exposes the service's own pair, so it cannot be shown by mistake.
 */
data class ServiceStatusResponse(
    /** One entry per environment the service currently runs in, by environment name. Empty while it runs nowhere. */
    val environments: List<ServiceEnvironmentStatusResponse>,
)

/** One environment of a service, as the deployment running there reports it. */
data class ServiceEnvironmentStatusResponse(
    /** The deployment these readings are of, so a reader can open the rollout they are about. */
    val deployment: String,
    val environment: NamedResourceReferenceResponse,
    /** The configuration version running there, which is not always the service's newest. */
    val version: Int,
    val status: DeploymentStatus,
    val statusTone: StatusTone,
    /**
     * `healthy`, `unhealthy` or `unknown`, and `not_checked` for a type that has no health check
     * at all (see [HEALTH_NOT_CHECKED]). Also `unknown` for a reading that went stale: health rows
     * are never wiped and carry no expiry, so a check that stopped running would otherwise leave
     * its last answer standing for good.
     */
    val health: String,
    /** When that health was read; null while nothing has ever read one for this deployment. */
    val healthTimestamp: Instant?,
    val statusTimestamp: Instant?,
)

/**
 * [staleAfter] is how old a health reading may be before it is reported as unknown, [now] is what
 * it is measured against, and [healthChecked] is whether the type takes readings at all.
 */
fun DeploymentEntity.toEnvironmentStatusResponse(
    staleAfter: Duration,
    now: Instant,
    healthChecked: Boolean,
): ServiceEnvironmentStatusResponse {
    // A deployment nothing ever read a health for carries the repository's default, stamped with
    // the epoch - that is "never read", not a reading from 1970, and it has no timestamp to show.
    val read = health.timestamp.takeIf { it.isAfter(Instant.EPOCH) }
    val stale = read != null && Duration.between(read, now) > staleAfter

    return ServiceEnvironmentStatusResponse(
        deployment = id.uuid.toString(),
        environment =
            NamedResourceReferenceResponse(
                id = environment.id.uuid.toString(),
                resourceId = environment.resourceId.id,
                name = environment.name.name,
            ),
        version = version,
        status = status.status,
        statusTone = status.status.tone,
        health = reportedHealth(if (stale) HealthStatus.unknown else health.status, healthChecked),
        healthTimestamp = read,
        statusTimestamp = status.timestamp.takeIf { it.isAfter(Instant.EPOCH) },
    )
}
