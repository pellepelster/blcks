package de.solidblocks.cloud.backend.server.maintenance

sealed interface ServerMaintenanceResult {
    data class Checked(
        val status: NeedrestartStatus,
    ) : ServerMaintenanceResult

    data object NotInstalled : ServerMaintenanceResult

    data class Failed(
        val reason: String,
    ) : ServerMaintenanceResult
}
