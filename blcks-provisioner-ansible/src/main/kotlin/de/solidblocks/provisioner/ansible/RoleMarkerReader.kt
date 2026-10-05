package de.solidblocks.provisioner.ansible

import de.solidblocks.cloud.ansible.roles.RoleMarkers
import de.solidblocks.cloud.api.resources.ServerResourceRuntime
import de.solidblocks.ssh.HostKeyMismatchException
import de.solidblocks.ssh.HostVerification
import de.solidblocks.ssh.SSHClient
import de.solidblocks.ssh.SSHKeyUtils
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.stereotype.Component
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.time.Duration.Companion.seconds

sealed interface RoleMarkerReadResult {
    data class Markers(
        val markers: Map<String, String>,
    ) : RoleMarkerReadResult

    data object Unreachable : RoleMarkerReadResult

    data class WrongHostIdentity(
        val host: String,
    ) : RoleMarkerReadResult
}

interface RoleMarkerReader {
    fun read(
        machine: ServerResourceRuntime,
        user: String,
        privateKey: String,
        hostPublicKey: String,
        scope: String,
    ): RoleMarkerReadResult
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
    ): RoleMarkerReadResult {
        val host = machine.ipAddress ?: return RoleMarkerReadResult.Unreachable

        if (!portOpen(host, machine.sshPort)) {
            logger.debug { "$host:${machine.sshPort} is not accepting ssh, cannot read role markers" }
            return RoleMarkerReadResult.Unreachable
        }

        return try {
            SSHClient(
                host,
                SSHKeyUtils.loadKey(privateKey),
                HostVerification.Pinned(hostPublicKey),
                username = user,
                port = machine.sshPort,
            ).use { ssh ->
                val result = ssh.command(RoleMarkers.readCommand(scope), READ_TIMEOUT)
                if (result.exitCode != 0) {
                    logger.warn { "reading role markers of '$scope' from $host failed: ${result.stdErr}" }
                    RoleMarkerReadResult.Unreachable
                } else {
                    RoleMarkerReadResult.Markers(RoleMarkers.parse(result.stdOut))
                }
            }
        } catch (e: HostKeyMismatchException) {
            logger.warn { "the machine at $host is not the one '$scope' belongs to: it presents a different host key" }
            RoleMarkerReadResult.WrongHostIdentity(host)
        } catch (e: Exception) {
            logger.info { "could not read the role markers of '$scope' from $host: ${e.message}" }
            RoleMarkerReadResult.Unreachable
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

        private val READ_TIMEOUT = 10.seconds
    }
}
