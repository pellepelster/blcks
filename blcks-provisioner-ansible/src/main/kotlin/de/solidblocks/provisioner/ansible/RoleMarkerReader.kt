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
    /**
     * What the machine reports, by role name. An empty map is an answer: the roles were never
     * applied to it.
     */
    data class Markers(
        val markers: Map<String, String>,
    ) : RoleMarkerReadResult

    /**
     * The machine could not be asked - no address yet, ssh not answering, the read itself failed.
     * Says nothing about the roles either way, and may well resolve on the next pass.
     */
    data object Unreachable : RoleMarkerReadResult

    /**
     * A machine answered on the address, with a host key other than the one pinned for this
     * server: it is not the machine this server was provisioned as.
     *
     * Kept apart from [Unreachable] because waiting does not fix it. A machine of that name that
     * blcks did not create - one left behind by a server that was deleted, one made by hand -
     * answers every probe and passes no check, and folding that into "could not ask" leaves the
     * server to be judged by the run before it, which succeeded against a machine that is gone.
     */
    data class WrongHostIdentity(
        val host: String,
    ) : RoleMarkerReadResult
}

/**
 * Reads back what a machine says was applied to it - the markers of [RoleMarkers].
 *
 * Behind an interface for the same reason the postgresql connections are: the diff reaches a
 * machine over ssh, and a test of what the diff decides has no machine to reach.
 */
interface RoleMarkerReader {
    /** The markers of [scope] on [machine], or why they could not be read. */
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

        // A diff runs on a timer, against machines that are legitimately down or still booting.
        // Probing the port first keeps that from costing an ssh handshake's worth of waiting each
        // time; the apply is where waiting for a machine to come up belongs.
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
            // Not a machine on its way up: a machine that is somebody else. Reported rather than
            // waited out - see [RoleMarkerReadResult.WrongHostIdentity].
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

        /**
         * How long the read itself may take, well short of [SSHClient]'s own default.
         *
         * The command lists a handful of small files and is done in milliseconds, so the only way
         * to reach this is a machine that stops answering with the channel already open - and a
         * diff that then waits a whole minute outlives the budget a job drain gives it to stop
         * (`JobManager.DEFAULT_DRAIN_TIMEOUT`), because an ssh call in flight cannot be
         * interrupted. A probe that is over long before that is what keeps a machine going away
         * from stalling the drain.
         */
        private val READ_TIMEOUT = 10.seconds
    }
}
