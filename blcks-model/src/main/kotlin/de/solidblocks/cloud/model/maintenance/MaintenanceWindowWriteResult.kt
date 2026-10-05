package de.solidblocks.cloud.model.maintenance

sealed interface MaintenanceWindowWriteResult {
    data object Written : MaintenanceWindowWriteResult

    data object NotFound : MaintenanceWindowWriteResult

    data object NotActive : MaintenanceWindowWriteResult
}
