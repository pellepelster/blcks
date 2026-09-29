package de.solidblocks.cloud.backend.server.maintenance

/** What one maintenance check of a server found. */
sealed interface ServerMaintenanceResult {
    /** needrestart ran and answered with [status]. */
    data class Checked(
        val status: NeedrestartStatus,
    ) : ServerMaintenanceResult

    /** The server has no needrestart, e.g. because the common role did not run since it was added. */
    data object NotInstalled : ServerMaintenanceResult

    /**
     * The server could not be asked, or needrestart gave no usable answer. [reason] is for the log
     * of the controller only; it can hold what the server wrote to stderr.
     */
    data class Failed(
        val reason: String,
    ) : ServerMaintenanceResult
}
