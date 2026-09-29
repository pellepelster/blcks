package de.solidblocks.cloud.backend.server.model

import de.solidblocks.cloud.backend.environment.model.MaintenanceWindowOccurrenceResponse
import de.solidblocks.cloud.backend.server.maintenance.KernelState
import de.solidblocks.cloud.backend.server.maintenance.MicrocodeState
import de.solidblocks.cloud.backend.server.maintenance.NeedrestartKernel
import de.solidblocks.cloud.backend.server.maintenance.NeedrestartMicrocode
import de.solidblocks.cloud.backend.server.maintenance.ServerMaintenanceResult
import de.solidblocks.cloud.backend.server.maintenance.ServerMaintenanceState
import java.time.Instant

/** The result of the last maintenance check of a server. */
enum class ServerMaintenanceStatus {
    /** needrestart ran, and the server runs the kernel it has installed. */
    CHECKED,

    /** needrestart ran, and the server has to reboot to run the kernel it has installed. */
    REBOOT_REQUIRED,

    /** The server has no needrestart. */
    NOT_INSTALLED,

    /** The server could not be asked, or needrestart gave no usable answer. */
    FAILED,
}

data class ServerMaintenanceKernelResponse(
    /** The release of the running kernel, e.g. `6.1.0-18-amd64`. */
    val current: String?,
    /** The release of the installed kernel, which the server boots next. */
    val expected: String?,
    val state: KernelState,
)

data class ServerMaintenanceMicrocodeResponse(
    val current: String?,
    val expected: String?,
    val state: MicrocodeState,
)

/**
 * What the last maintenance check found on a server. The controller keeps it in memory only, so
 * after a start of the controller a server reads as not [checked] until its first check is done.
 */
data class ServerMaintenanceResponse(
    /** False while the server was not checked since the start of the controller; all else is then empty. */
    val checked: Boolean,
    val checkedAt: Instant?,
    val status: ServerMaintenanceStatus?,
    /** Null unless [status] is [ServerMaintenanceStatus.CHECKED] or [ServerMaintenanceStatus.REBOOT_REQUIRED]. */
    val kernel: ServerMaintenanceKernelResponse?,
    val microcode: ServerMaintenanceMicrocodeResponse?,
    /** The systemd units that still run code an update replaced. */
    val services: List<String>,
    /**
     * The window of the server's environment that is open now, or else the next one; null when the
     * environment has none. A server that needs it is restarted then, on its own.
     */
    val nextWindow: MaintenanceWindowOccurrenceResponse? = null,
    /** True while the server is being restarted. */
    val restarting: Boolean = false,
    /**
     * Whether a restart can be asked for by hand: the server needs one, and its environment has no
     * window that would restart it on its own. See `triggerServerMaintenance`.
     */
    val canTrigger: Boolean = false,
) {
    companion object {
        val NOT_CHECKED = ServerMaintenanceResponse(false, null, null, null, null, emptyList())
    }
}

fun ServerMaintenanceState?.toResponse(): ServerMaintenanceResponse {
    if (this == null) {
        return ServerMaintenanceResponse.NOT_CHECKED
    }

    return when (result) {
        is ServerMaintenanceResult.Checked ->
            ServerMaintenanceResponse(
                checked = true,
                checkedAt = checkedAt,
                status =
                    if (result.status.rebootRequired) {
                        ServerMaintenanceStatus.REBOOT_REQUIRED
                    } else {
                        ServerMaintenanceStatus.CHECKED
                    },
                kernel = result.status.kernel?.toResponse(),
                microcode = result.status.microcode?.toResponse(),
                services = result.status.services,
            )
        // the reason of a failure stays in the log of the controller: it can hold what the server
        // wrote to stderr, and a tenant cannot act on it
        ServerMaintenanceResult.NotInstalled -> withoutAnswer(ServerMaintenanceStatus.NOT_INSTALLED)
        is ServerMaintenanceResult.Failed -> withoutAnswer(ServerMaintenanceStatus.FAILED)
    }
}

private fun ServerMaintenanceState.withoutAnswer(status: ServerMaintenanceStatus) =
    ServerMaintenanceResponse(true, checkedAt, status, null, null, emptyList())

private fun NeedrestartKernel.toResponse() = ServerMaintenanceKernelResponse(current, expected, state)

private fun NeedrestartMicrocode.toResponse() = ServerMaintenanceMicrocodeResponse(current, expected, state)
