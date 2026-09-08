package de.solidblocks.cloud.controller.service.model

import de.solidblocks.base.entities.EntityId
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.ssh.SSHClient
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * What a [de.solidblocks.cloud.controller.service.ServiceManager] is handed to answer whether its
 * deployment is healthy. The job opens and closes the session, so a manager says what a healthy
 * instance answers and knows nothing about how the machine is reached.
 *
 * The session opens at the first [forwardPort] or [command], so a type that probes something else
 * pays for no connection.
 *
 * A probe runs inside the job's own group, and a superseding deployment waits for it to stop (see
 * [de.solidblocks.cloud.controller.jobs.JobManager.stopAndDeleteAllJobsForEntity]). Keep the
 * timeouts short and call [checkInterrupted] between probes.
 *
 * Not thread safe: a health check runs its probes one after the other.
 */
interface DeploymentHealthContext {
    val deployment: DeploymentEntity

    /**
     * The configuration of the version this deployment pinned, not the newest one: a probe reads
     * what is deployed.
     */
    val configuration: Map<String, Any>

    /**
     * The value of [type] at the generation this deployment pinned, not the active one, the same
     * way [configuration] is the pinned version. A manager reading the secret itself would take
     * the active generation, and a rotation would then report every running deployment unhealthy.
     *
     * Null when the pair has no such secret.
     */
    fun <ID : EntityId> secret(
        type: SecretType<ID>,
        scope: ID,
    ): String?

    /**
     * Runs [block] with a local port that reaches [remotePort] on the deployment's machine. The
     * block opens a normal local connection, so a probe can be jdbc, http or anything else.
     */
    fun <T> forwardPort(
        remotePort: Int,
        block: (localPort: Int) -> T,
    ): T

    /** Runs [command] on the deployment's machine. */
    fun command(
        command: String,
        timeout: Duration = DEFAULT_PROBE_TIMEOUT,
    ): SSHClient.SSHCommandResult

    /**
     * Stops the health check when the scheduler asked the run to stop. Throws
     * [de.solidblocks.cloud.controller.jobs.JobInterruptedException], which the job passes on.
     */
    fun checkInterrupted(step: String)

    companion object {
        /** What a probe of a service that answers at all takes; see the note about the drain. */
        val DEFAULT_PROBE_TIMEOUT = 5.seconds
    }
}

/**
 * The deployment's machine cannot be reached: no address yet, no login, or no ssh session.
 *
 * Reported apart from a failed probe, because it says nothing about the deployment.
 * [de.solidblocks.cloud.backend.server.ServerHealthCheckJob] answers for the machine, so the
 * deployment records [de.solidblocks.cloud.api.health.HealthStatus.unknown].
 */
class DeploymentUnreachableException(
    message: String,
    cause: Throwable? = null,
) : RuntimeException(message, cause)
