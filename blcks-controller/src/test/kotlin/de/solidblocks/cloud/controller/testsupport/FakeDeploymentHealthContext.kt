package de.solidblocks.cloud.controller.testsupport

import de.solidblocks.base.entities.EntityId
import de.solidblocks.cloud.controller.service.model.DeploymentHealthContext
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.ssh.SSHClient
import kotlin.time.Duration

/**
 * A [DeploymentHealthContext] with no machine behind it, which is what the interface exists for: a
 * health check is tested against something answering on a local port.
 *
 * [forwardTo] turns the port a manager asks for into the local port the test wants it to reach.
 * Left out, a probe that forwards anything fails the test.
 *
 * [secrets] is what the deployment was made with, by secret name. A probe that asks for one the
 * test did not name gets null, the case a manager reports no health for.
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
    private val secrets: Map<String, String> = emptyMap(),
) : DeploymentHealthContext {
    /** The remote ports the health check asked for, in order. */
    val forwarded = mutableListOf<Int>()

    /** The steps the health check announced before it could be stopped. */
    val interrupted = mutableListOf<String>()

    /** Thrown at the next [checkInterrupted], for a test of a health check that is stopped. */
    var interruptWith: RuntimeException? = null

    /** The secrets the health check asked for, in order. */
    val read = mutableListOf<String>()

    override fun <ID : EntityId> secret(
        type: SecretType<ID>,
        scope: ID,
    ): String? {
        read.add(type.secretName)
        return secrets[type.secretName]
    }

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
