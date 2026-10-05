package de.solidblocks.cloud.backend.server.maintenance

import de.solidblocks.cloud.backend.server.ServerSshAccess
import de.solidblocks.ssh.HostVerification
import de.solidblocks.ssh.SSHClient
import de.solidblocks.ssh.SSHKeyUtils
import org.springframework.stereotype.Component
import kotlin.time.Duration.Companion.minutes

@Component
class ServerMaintenanceCheck {
    fun check(access: ServerSshAccess): ServerMaintenanceResult {
        val result =
            try {
                SSHClient(
                    access.host,
                    SSHKeyUtils.loadKey(access.privateKey),
                    HostVerification.Pinned(access.hostPublicKey),
                    username = access.user,
                ).use { it.command(COMMAND, TIMEOUT) }
            } catch (e: Exception) {
                return ServerMaintenanceResult.Failed(e.message ?: e.toString())
            }

        return interpret(result.exitCode, result.stdOut, result.stdErr)
    }

    companion object {
        val TIMEOUT = 2.minutes

        const val NOT_INSTALLED_EXIT_CODE = 127

        const val COMMAND =
            "if [ ! -x /usr/sbin/needrestart ]; then exit $NOT_INSTALLED_EXIT_CODE; fi; " +
                "sudo -n /usr/sbin/needrestart -b -r l"

        fun interpret(
            exitCode: Int,
            stdOut: String,
            stdErr: String,
        ): ServerMaintenanceResult {
            if (exitCode == NOT_INSTALLED_EXIT_CODE) {
                return ServerMaintenanceResult.NotInstalled
            }

            if (exitCode != 0) {
                return ServerMaintenanceResult.Failed("needrestart exited with $exitCode: ${stdErr.trim()}")
            }

            return try {
                ServerMaintenanceResult.Checked(NeedrestartParser.parse(stdOut))
            } catch (e: NeedrestartParseException) {
                ServerMaintenanceResult.Failed(e.message ?: e.toString())
            }
        }
    }
}
