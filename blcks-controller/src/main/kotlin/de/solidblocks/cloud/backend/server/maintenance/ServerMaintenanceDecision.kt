package de.solidblocks.cloud.backend.server.maintenance

import de.solidblocks.base.schedule.MaintenanceWindow
import de.solidblocks.base.schedule.MaintenanceWindowOccurrence
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.model.servers.ServerStatus
import java.time.Duration
import java.time.Instant

sealed interface ServerMaintenanceDecision {
    data class Restart(
        val occurrence: MaintenanceWindowOccurrence?,
        val check: ServerMaintenanceResult.Checked,
    ) : ServerMaintenanceDecision

    data class Skip(
        val reason: String,
    ) : ServerMaintenanceDecision
}

data class ServerMaintenanceInput(
    val enabled: Boolean,
    val window: MaintenanceWindow?,
    val status: ServerStatus?,
    val health: HealthStatus?,
    val lastReboot: Instant?,
    val now: Instant,
    val rebootTimeout: Duration,
    val manual: Boolean = false,
)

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

            val open = window.occurrenceAfter(input.now)
            if (Duration.between(input.now, open.end) < input.rebootTimeout) {
                return skip("the maintenance window closes before a restart could be through")
            }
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
