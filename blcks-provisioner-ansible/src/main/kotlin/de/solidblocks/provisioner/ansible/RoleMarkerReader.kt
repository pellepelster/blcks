package de.solidblocks.provisioner.ansible

import de.solidblocks.cloud.ansible.roles.RoleMarkers
import de.solidblocks.cloud.api.resources.ServerResourceRuntime
import de.solidblocks.ssh.HostVerification
import de.solidblocks.ssh.SSHClient
import de.solidblocks.ssh.SSHKeyUtils
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.stereotype.Component
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Reads back what a machine says was applied to it - the markers of [RoleMarkers].
 *
 * Behind an interface for the same reason the postgresql connections are: the diff reaches a
 * machine over ssh, and a test of what the diff decides has no machine to reach.
 */
interface RoleMarkerReader {
    /**
     * The markers of [scope] on [machine], by role name. Null when the machine could not be asked -
     * no address yet, ssh not answering, the key rejected - which says nothing about the roles and
     * is not an empty set of markers, which says they were never applied.
     */
    fun read(
        machine: ServerResourceRuntime,
        user: String,
        privateKey: String,
        hostPublicKey: String,
        scope: String,
    ): Map<String, String>?
}

@Component
class SshRoleMarkerReader : RoleMarkerReader {
    private val logger = KotlinLogging.logger {}

    override fun read(
        machine: ServerResourceRuntime,
        user: String,
        privateKey: String,
        hostPublicKey: String,
        scope: String,
    ): Map<String, String>? {
        val host = machine.ipAddress ?: return null

        // A diff runs on a timer, against machines that are legitimately down or still booting.
        // Probing the port first keeps that from costing an ssh handshake's worth of waiting each
        // time; the apply is where waiting for a machine to come up belongs.
        if (!portOpen(host, machine.sshPort)) {
            logger.debug { "$host:${machine.sshPort} is not accepting ssh, cannot read role markers" }
            return null
        }

        return try {
            SSHClient(
                host,
                SSHKeyUtils.loadKey(privateKey),
                HostVerification.Pinned(hostPublicKey),
                username = user,
                port = machine.sshPort,
            ).use { ssh ->
                val result = ssh.command(RoleMarkers.readCommand(scope))
                if (result.exitCode != 0) {
                    logger.warn { "reading role markers of '$scope' from $host failed: ${result.stdErr}" }
                    null
                } else {
                    RoleMarkers.parse(result.stdOut)
                }
            }
        } catch (e: Exception) {
            logger.info { "could not read the role markers of '$scope' from $host: ${e.message}" }
            null
        }
    }

    private fun portOpen(
        host: String,
        port: Int,
    ) = runCatching {
        Socket().use { it.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MILLIS) }
    }.isSuccess

    companion object {
        private const val CONNECT_TIMEOUT_MILLIS = 5_000
    }
}
