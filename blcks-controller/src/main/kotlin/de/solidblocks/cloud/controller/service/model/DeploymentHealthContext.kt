package de.solidblocks.cloud.controller.service.model

import de.solidblocks.base.entities.EntityId
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.ssh.SSHClient
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

interface DeploymentHealthContext {
    val deployment: DeploymentEntity

    val configuration: Map<String, Any>

    fun <ID : EntityId> secret(
        type: SecretType<ID>,
        scope: ID,
    ): String?

    fun <T> forwardPort(
        remotePort: Int,
        block: (localPort: Int) -> T,
    ): T

    fun command(
        command: String,
        timeout: Duration = DEFAULT_PROBE_TIMEOUT,
    ): SSHClient.SSHCommandResult

    fun checkInterrupted(step: String)

    companion object {
        val DEFAULT_PROBE_TIMEOUT = 5.seconds
    }
}

class DeploymentUnreachableException(
    message: String,
    cause: Throwable? = null,
) : RuntimeException(message, cause)
