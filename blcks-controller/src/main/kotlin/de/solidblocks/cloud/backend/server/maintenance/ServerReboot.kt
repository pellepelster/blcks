package de.solidblocks.cloud.backend.server.maintenance

import de.solidblocks.cloud.backend.server.ServerSshAccess
import de.solidblocks.ssh.HostVerification
import de.solidblocks.ssh.SSHClient
import de.solidblocks.ssh.SSHKeyUtils
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.stereotype.Component
import java.time.Duration
import java.time.Instant
import kotlin.time.Duration.Companion.seconds

/** How a [ServerReboot] ended. */
sealed interface ServerRebootResult {
    /** The server answers again, with a boot id other than the one before the restart. */
    data object Back : ServerRebootResult

    /** The restart was sent, but the server did not answer as restarted before the timeout. */
    data object Timeout : ServerRebootResult

    /** The restart could not be sent; [reason] is for the log of the controller only. */
    data class Failed(
        val reason: String,
    ) : ServerRebootResult
}

/**
 * Restarts a server over ssh and waits until it is back.
 *
 * The restart is handed to systemd a few seconds ahead, so the command returns and the session
 * closes cleanly before the machine goes down; a session that breaks is not taken as a failure to
 * send. The same call reads the boot id, and the server counts as back once it answers with
 * another one: a server that did not go down yet answers with the old id and is not taken for one
 * that came back.
 */
@Component
class ServerReboot {
    private val logger = KotlinLogging.logger {}

    /**
     * Restarts the server of [access] and waits up to [timeout] for it; [checkInterrupted] is
     * called between the attempts and throws when the job is to stop. Never throws otherwise.
     */
    fun reboot(
        access: ServerSshAccess,
        timeout: Duration,
        checkInterrupted: () -> Unit,
    ): ServerRebootResult {
        val bootId =
            try {
                val result = connect(access).use { it.command(COMMAND, COMMAND_TIMEOUT) }
                if (result.exitCode != 0) {
                    return ServerRebootResult.Failed("restart exited with ${result.exitCode}: ${result.stdErr.trim()}")
                }
                result.stdOut.trim()
            } catch (e: Exception) {
                return ServerRebootResult.Failed(e.message ?: e.toString())
            }

        val deadline = Instant.now().plus(timeout)
        while (Instant.now().isBefore(deadline)) {
            checkInterrupted()
            Thread.sleep(POLL_INTERVAL.toMillis())

            val current =
                try {
                    connect(access).use { it.command(BOOT_ID, COMMAND_TIMEOUT) }.stdOut.trim()
                } catch (e: Exception) {
                    // down, or not up yet
                    logger.debug { "${access.host} does not answer yet: ${e.message}" }
                    continue
                }
            if (current.isNotEmpty() && current != bootId) {
                return ServerRebootResult.Back
            }
        }
        return ServerRebootResult.Timeout
    }

    private fun connect(access: ServerSshAccess) =
        SSHClient(
            access.host,
            SSHKeyUtils.loadKey(access.privateKey),
            HostVerification.Pinned(access.hostPublicKey),
            username = access.user,
        )

    companion object {
        private val COMMAND_TIMEOUT = 30.seconds

        /** Between two attempts to reach the server while it restarts. */
        private val POLL_INTERVAL: Duration = Duration.ofSeconds(10)

        /** Changes with every boot, so it tells a restarted server from one that did not go down. */
        const val BOOT_ID = "cat /proc/sys/kernel/random/boot_id"

        /**
         * Prints the boot id, then hands the restart to systemd, 5 seconds ahead. `sudo -n` never
         * prompts, and is a no-op for root, which is the login on Hetzner.
         */
        const val COMMAND = "$BOOT_ID && sudo -n systemd-run --on-active=5s /bin/systemctl reboot >/dev/null"
    }
}
