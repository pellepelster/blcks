package de.solidblocks.cloud.controller.service.model

import de.solidblocks.base.entities.EntityId
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.ssh.SSHClient
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * What a [de.solidblocks.cloud.controller.service.ServiceManager] is handed to answer whether its
 * deployment is healthy. The job opens the session and closes it again, the same way
 * [de.solidblocks.cloud.backend.takeout.TakeoutJob] opens the archive a takeout writes into: a
 * manager says what a healthy instance answers, and knows nothing about how the machine is
 * reached.
 *
 * The session opens at the first [forwardPort] or [command] and not before, so a type that probes
 * something other than its machine pays for no connection.
 *
 * A probe runs inside the job's own group, and a deployment that is superseded waits for this run
 * to stop before it takes over (see [de.solidblocks.cloud.controller.jobs.JobManager
 * .stopAndDeleteAllJobsForEntity]). Keep the timeouts short, and call [checkInterrupted] between
 * probes, or a health check delays a rollout.
 *
 * Not thread safe: a health check runs its probes one after the other.
 */
interface DeploymentHealthContext {
    val deployment: DeploymentEntity

    /**
     * The configuration of the version this deployment rolled out, which is not the newest version
     * of the service. A probe reads what is deployed, not what somebody has configured since.
     */
    val configuration: Map<String, Any>

    /**
     * The value of [type] as this deployment rolled it out: the generation the deployment pinned,
     * and not whichever one is active now.
     *
     * A probe reads what is deployed, the same way [configuration] is the version that was rolled
     * out and not the newest one. A manager that read the secret itself would take the active
     * generation, and a rotation would then make every running deployment report unhealthy for
     * answering with the secret it was actually given - which is why the probe asks here rather
     * than reaching for a secret service of its own.
     *
     * Null when the pair has no such secret.
     */
    fun <ID : EntityId> secret(
        type: SecretType<ID>,
        scope: ID,
    ): String?

    /**
     * Runs [block] with a local port that reaches [remotePort] on the deployment's machine. What
     * the block opens is a normal local connection, so a probe can be a jdbc connection, an http
     * request, or anything else that speaks the protocol of the service.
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
 * The machine of the deployment cannot be reached at all: it has no address yet, no login, or the
 * ssh session does not open.
 *
 * Reported apart from a failed probe because it says nothing about the deployment. Whether the
 * machine answers is the question
 * [de.solidblocks.cloud.backend.server.ServerHealthCheckJob] answers, so the health check of the
 * deployment records [de.solidblocks.cloud.api.health.HealthStatus.unknown] and leaves the machine
 * to its owner.
 */
class DeploymentUnreachableException(
    message: String,
    cause: Throwable? = null,
) : RuntimeException(message, cause)
