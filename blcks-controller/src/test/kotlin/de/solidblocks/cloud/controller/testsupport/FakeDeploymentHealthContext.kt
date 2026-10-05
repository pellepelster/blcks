package de.solidblocks.cloud.controller.testsupport

import de.solidblocks.base.entities.EntityId
import de.solidblocks.cloud.controller.service.model.DeploymentHealthContext
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.ssh.SSHClient
import kotlin.time.Duration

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
    val forwarded = mutableListOf<Int>()

    val interrupted = mutableListOf<String>()

    var interruptWith: RuntimeException? = null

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
