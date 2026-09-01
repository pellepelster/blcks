package de.solidblocks.cloud.controller.testsupport

import de.solidblocks.cloud.controller.service.model.DeploymentHealthContext
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.ssh.SSHClient
import kotlin.time.Duration

/**
 * A [DeploymentHealthContext] with no machine behind it, which is what the interface exists for: a
 * health check is tested against something that answers on a local port, and never against a
 * provisioned server.
 *
 * [forwardTo] turns the port a manager asks for into the local port the test wants it to reach - a
 * local http server, a closed port, a container. Left out, a probe that forwards anything fails
 * the test, so a manager that was not supposed to reach the machine says so.
 */
class FakeDeploymentHealthContext(
    override val deployment: DeploymentEntity,
    override val configuration: Map<String, Any> = emptyMap(),
    private val forwardTo: (remotePort: Int) -> Int = {
        throw IllegalStateException("the health check forwarded port $it, which this test did not expect")
    },
    private val commands: (String) -> SSHClient.SSHCommandResult = {
        throw IllegalStateException("the health check ran '$it', which this test did not expect")
    },
) : DeploymentHealthContext {
    /** The remote ports the health check asked for, in order. */
    val forwarded = mutableListOf<Int>()

    /** The steps the health check announced before it could be stopped. */
    val interrupted = mutableListOf<String>()

    /** Thrown at the next [checkInterrupted], for a test of a health check that is stopped. */
    var interruptWith: RuntimeException? = null

    override fun <T> forwardPort(
        remotePort: Int,
        block: (localPort: Int) -> T,
    ): T {
        forwarded.add(remotePort)
        return block(forwardTo(remotePort))
    }

    override fun command(
        command: String,
        timeout: Duration,
    ): SSHClient.SSHCommandResult = commands(command)

    override fun checkInterrupted(step: String) {
        interrupted.add(step)
        interruptWith?.let { throw it }
    }
}
