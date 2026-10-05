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

sealed interface ServerRebootResult {
    data object Back : ServerRebootResult

    data object Timeout : ServerRebootResult

    data class Failed(
        val reason: String,
    ) : ServerRebootResult
}

@Component
class ServerReboot {
    private val logger = KotlinLogging.logger {}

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

        private val POLL_INTERVAL: Duration = Duration.ofSeconds(10)

        const val BOOT_ID = "cat /proc/sys/kernel/random/boot_id"

        const val COMMAND = "$BOOT_ID && sudo -n systemd-run --on-active=5s /bin/systemctl reboot >/dev/null"
    }
}
