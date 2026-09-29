package de.solidblocks.base

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "solidblocks.servers")
class SolidblocksServersConfiguration(
    diffCheckInterval: Int = DEFAULT_DIFF_CHECK_INTERVAL,
    healthCheckInterval: Int = DEFAULT_HEALTH_CHECK_INTERVAL,
    healthCheckFailedInterval: Int = DEFAULT_HEALTH_CHECK_FAILED_INTERVAL,
    /**
     * Seconds between two maintenance checks of a server, which ask it with needrestart whether it
     * runs the kernel it has installed. A server is also checked at the start of the controller and
     * after each successful apply.
     */
    val maintenanceCheckInterval: Int = DEFAULT_MAINTENANCE_CHECK_INTERVAL,
    /**
     * Seconds between two runs of the maintenance job, which restarts a server that needs it while
     * the maintenance window of its environment is open. Short, so a window is not missed.
     */
    val maintenanceInterval: Int = DEFAULT_MAINTENANCE_INTERVAL,
    /**
     * Seconds a server may take to come back after a restart. A restart only starts while the
     * window has at least this much left, and the job holds the server's lock for as long.
     */
    val maintenanceRebootTimeout: Int = DEFAULT_MAINTENANCE_REBOOT_TIMEOUT,
    /** Off, the maintenance job still runs its checks, but never restarts a server. */
    val maintenanceRebootEnabled: Boolean = true,
) : JobConfiguration(diffCheckInterval, healthCheckInterval, healthCheckFailedInterval, "solidblocks.servers") {
    init {
        require(maintenanceCheckInterval > 0) { "solidblocks.servers.maintenance-check-interval must be > 0" }
        require(maintenanceInterval > 0) { "solidblocks.servers.maintenance-interval must be > 0" }
        require(maintenanceRebootTimeout > 0) { "solidblocks.servers.maintenance-reboot-timeout must be > 0" }
    }

    companion object {
        /** 12 hours: an update installs a kernel at most once a day. */
        const val DEFAULT_MAINTENANCE_CHECK_INTERVAL = 12 * 60 * 60

        /** 5 minutes, well inside the shortest window of an hour. */
        const val DEFAULT_MAINTENANCE_INTERVAL = 5 * 60

        /** 10 minutes: a restart takes one or two, the rest is room for a slow provider. */
        const val DEFAULT_MAINTENANCE_REBOOT_TIMEOUT = 10 * 60
    }
}
