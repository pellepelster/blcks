package de.solidblocks.cloud.backend.server.maintenance

import de.solidblocks.base.schedule.MaintenanceWindow
import de.solidblocks.base.schedule.MaintenanceWindowOccurrence
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.model.servers.ServerStatus
import java.time.Duration
import java.time.Instant

/** Whether [ServerMaintenanceJob] restarts a server on this run, and why not. */
sealed interface ServerMaintenanceDecision {
    /**
     * Restart now, inside [occurrence] of the maintenance window, or without one when it was asked
     * for by hand. [check] is the fresh check that asked for it.
     */
    data class Restart(
        val occurrence: MaintenanceWindowOccurrence?,
        val check: ServerMaintenanceResult.Checked,
    ) : ServerMaintenanceDecision

    /** Leave the server alone; [reason] is for the log of the controller. */
    data class Skip(
        val reason: String,
    ) : ServerMaintenanceDecision
}

/** What [decide] reads about one server, apart from the check it runs last. */
data class ServerMaintenanceInput(
    /** Off switch of the restarts, `solidblocks.servers.maintenance-reboot-enabled`. */
    val enabled: Boolean,
    /** The maintenance window of the server's environment; null when it has none. */
    val window: MaintenanceWindow?,
    val status: ServerStatus?,
    val health: HealthStatus?,
    /** When the server was last restarted by the job, since the start of the controller. */
    val lastReboot: Instant?,
    val now: Instant,
    /** How long a restart may take; the window has to have at least this much left. */
    val rebootTimeout: Duration,
    /**
     * Asked for by hand, from the maintenance tab of a server whose environment has no window.
     * Such a restart runs now, so the window rules do not apply; all others do.
     */
    val manual: Boolean = false,
)

/**
 * Decides whether a server is restarted now. All rules are here, so they are tested without ssh.
 *
 * The rules that need no server go first. [check] asks the server with needrestart, and is called
 * last, only when everything else allows a restart: a stored check can be up to 12 hours old, and
 * a restart that is not needed any more is an outage for nothing.
 */
fun decide(
    input: ServerMaintenanceInput,
    check: () -> ServerMaintenanceResult,
): ServerMaintenanceDecision {
    val skip = ServerMaintenanceDecision::Skip
    if (!input.enabled) return skip("restarts are switched off")

    val window = input.window
    if (window == null && !input.manual) return skip("the environment has no maintenance window")
    if (input.status != ServerStatus.idle) return skip("the server is not idle but '${input.status}'")
    if (input.health != HealthStatus.healthy) return skip("the server is not healthy but '${input.health}'")

    val occurrence =
        if (input.manual) {
            null
        } else {
            window!!
            if (!window.isOpen(input.now)) return skip("the maintenance window is not open")

            // the window open at `now`, because it is open
            val open = window.occurrenceAfter(input.now)
            if (Duration.between(input.now, open.end) < input.rebootTimeout) {
                return skip("the maintenance window closes before a restart could be through")
            }
            // one restart a window: a server that still needs one after it would otherwise be
            // restarted again and again, for example when it does not boot into its new kernel
            if (input.lastReboot != null && input.lastReboot in open) {
                return skip("the server was already restarted in this maintenance window")
            }
            open
        }

    return when (val result = check()) {
        is ServerMaintenanceResult.Checked ->
            if (result.status.rebootRequired) {
                ServerMaintenanceDecision.Restart(occurrence, result)
            } else {
                skip("the server needs no restart")
            }
        ServerMaintenanceResult.NotInstalled -> skip("the server has no needrestart")
        is ServerMaintenanceResult.Failed -> skip("the check of the server failed: ${result.reason}")
    }
}
