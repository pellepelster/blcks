package de.solidblocks.cloud.model.maintenance

/**
 * What [MaintenanceWindowsRepository.set] or [MaintenanceWindowsRepository.remove] did, or why it
 * did nothing. Typed rather than thrown, like
 * [de.solidblocks.cloud.model.environments.EnvironmentDeletionResult].
 */
sealed interface MaintenanceWindowWriteResult {
    data object Written : MaintenanceWindowWriteResult

    /** The environment is not there, or not visible with the given permissions. */
    data object NotFound : MaintenanceWindowWriteResult

    /** The environment is deleted or about to be; its window does not change any more. */
    data object NotActive : MaintenanceWindowWriteResult
}
