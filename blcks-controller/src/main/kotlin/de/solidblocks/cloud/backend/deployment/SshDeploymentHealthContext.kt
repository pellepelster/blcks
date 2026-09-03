package de.solidblocks.cloud.backend.deployment

import de.solidblocks.base.entities.EntityId
import de.solidblocks.cloud.backend.server.ServerService
import de.solidblocks.cloud.controller.service.model.DeploymentHealthContext
import de.solidblocks.cloud.controller.service.model.DeploymentUnreachableException
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.ssh.HostVerification
import de.solidblocks.ssh.SSHClient
import de.solidblocks.ssh.SSHKeyUtils
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlin.time.Duration

/**
 * A [DeploymentHealthContext] that reaches the deployment's machine over ssh, the same way
 * [de.solidblocks.cloud.controller.services.postgresqlstandalone.PostgresqlDump] reaches it.
 *
 * The session opens at the first use and [close] releases it, so a manager that probes nothing on
 * the machine opens no session. Everything that stops the machine from being reached is reported
 * as [DeploymentUnreachableException]: it says nothing about the deployment, and the job records
 * `unknown` for it rather than blaming the service.
 *
 * Internal on purpose: a service manager sees the interface, and a test gives it one of its own.
 */
internal class SshDeploymentHealthContext(
    override val deployment: DeploymentEntity,
    override val configuration: Map<String, Any>,
    private val serverService: ServerService,
    private val deploymentSecretService: DeploymentSecretService,
    /** The job's own [de.solidblocks.cloud.controller.jobs.BaseEntityJob.checkInterrupted]. */
    private val onCheckInterrupted: (String) -> Unit,
) : DeploymentHealthContext,
    AutoCloseable {
    private val logger = KotlinLogging.logger {}

    private var client: SSHClient? = null

    override fun <ID : EntityId> secret(
        type: SecretType<ID>,
        scope: ID,
    ): String? = deploymentSecretService.secret(deployment.id, type, scope)

    override fun <T> forwardPort(
        remotePort: Int,
        block: (localPort: Int) -> T,
    ): T = ssh().forwardPort(remotePort) { block(it) }

    override fun command(
        command: String,
        timeout: Duration,
    ): SSHClient.SSHCommandResult = ssh().command(command, timeout)

    override fun checkInterrupted(step: String) = onCheckInterrupted(step)

    private fun ssh(): SSHClient = client ?: open().also { client = it }

    private fun open(): SSHClient {
        val server =
            deployment.server
                ?: throw DeploymentUnreachableException("${deployment.logText()} runs on no machine")

        val view =
            serverService.get(server.id, adminPermissions())
                ?: throw DeploymentUnreachableException("${deployment.logText()} references a machine that is gone")

        val access =
            serverService.sshAccess(view.server)
                ?: throw DeploymentUnreachableException("${server.logText()} cannot be reached over ssh yet")

        return try {
            SSHClient(
                access.host,
                SSHKeyUtils.loadKey(access.privateKey),
                HostVerification.Pinned(access.hostPublicKey),
                username = access.user,
            )
        } catch (e: Exception) {
            throw DeploymentUnreachableException("the ssh session to ${server.logText()} did not open", e)
        }
    }

    /** Closing a session that is already gone is not a fault of the health check. */
    override fun close() {
        val open = client ?: return
        client = null
        runCatching { open.close() }
            .onFailure { logger.debug(it) { "closing the ssh session of ${deployment.logText()} failed" } }
    }
}
