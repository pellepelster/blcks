package de.solidblocks.cloud.backend.server.model

import de.solidblocks.cloud.backend.environment.model.MaintenanceWindowOccurrenceResponse
import de.solidblocks.cloud.backend.server.maintenance.KernelState
import de.solidblocks.cloud.backend.server.maintenance.MicrocodeState
import de.solidblocks.cloud.backend.server.maintenance.NeedrestartKernel
import de.solidblocks.cloud.backend.server.maintenance.NeedrestartMicrocode
import de.solidblocks.cloud.backend.server.maintenance.ServerMaintenanceResult
import de.solidblocks.cloud.backend.server.maintenance.ServerMaintenanceState
import java.time.Instant

enum class ServerMaintenanceStatus {
    CHECKED,

    REBOOT_REQUIRED,

    NOT_INSTALLED,

    FAILED,
}

data class ServerMaintenanceKernelResponse(
    val current: String?,
    val expected: String?,
    val state: KernelState,
)

data class ServerMaintenanceMicrocodeResponse(
    val current: String?,
    val expected: String?,
    val state: MicrocodeState,
)

data class ServerMaintenanceResponse(
    val checked: Boolean,
    val checkedAt: Instant?,
    val status: ServerMaintenanceStatus?,
    val kernel: ServerMaintenanceKernelResponse?,
    val microcode: ServerMaintenanceMicrocodeResponse?,
    val services: List<String>,
    val nextWindow: MaintenanceWindowOccurrenceResponse? = null,
    val restarting: Boolean = false,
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
        ServerMaintenanceResult.NotInstalled -> withoutAnswer(ServerMaintenanceStatus.NOT_INSTALLED)
        is ServerMaintenanceResult.Failed -> withoutAnswer(ServerMaintenanceStatus.FAILED)
    }
}

private fun ServerMaintenanceState.withoutAnswer(status: ServerMaintenanceStatus) =
    ServerMaintenanceResponse(true, checkedAt, status, null, null, emptyList())

private fun NeedrestartKernel.toResponse() = ServerMaintenanceKernelResponse(current, expected, state)

private fun NeedrestartMicrocode.toResponse() = ServerMaintenanceMicrocodeResponse(current, expected, state)
