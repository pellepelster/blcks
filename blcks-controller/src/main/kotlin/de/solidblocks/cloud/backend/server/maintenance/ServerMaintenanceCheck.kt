package de.solidblocks.cloud.backend.server.maintenance

import de.solidblocks.cloud.backend.server.ServerSshAccess
import de.solidblocks.ssh.HostVerification
import de.solidblocks.ssh.SSHClient
import de.solidblocks.ssh.SSHKeyUtils
import org.springframework.stereotype.Component
import kotlin.time.Duration.Companion.minutes

/**
 * Asks a server over ssh what needs a restart, with `needrestart -b`. The common role installs
 * needrestart and sets it to list only, so the check never restarts anything.
 */
@Component
class ServerMaintenanceCheck {
    /** Never throws: a server that cannot be asked is a [ServerMaintenanceResult.Failed]. */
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
        /** needrestart reads every process, which takes some seconds on a busy server. */
        val TIMEOUT = 2.minutes

        /** The exit code of [COMMAND] when the server has no needrestart. */
        const val NOT_INSTALLED_EXIT_CODE = 127

        /**
         * The absolute path, because `/usr/sbin` is not in the `PATH` of a login that is not root.
         * The test comes first, because `sudo` exits 1 for a missing command, like for any other
         * error. `sudo -n` never prompts: a prompt nothing answers holds the session until timeout.
         * `-r l` lists and never restarts, also where the configuration of the role is missing.
         */
        const val COMMAND =
            "if [ ! -x /usr/sbin/needrestart ]; then exit $NOT_INSTALLED_EXIT_CODE; fi; " +
                "sudo -n /usr/sbin/needrestart -b -r l"

        /** What the output of [COMMAND] says; separate from [check], so it is testable without ssh. */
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
