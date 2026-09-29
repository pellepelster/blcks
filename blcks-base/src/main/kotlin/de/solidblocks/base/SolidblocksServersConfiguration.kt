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
) : JobConfiguration(diffCheckInterval, healthCheckInterval, healthCheckFailedInterval, "solidblocks.servers") {
    init {
        require(maintenanceCheckInterval > 0) { "solidblocks.servers.maintenance-check-interval must be > 0" }
    }

    companion object {
        /** 12 hours: an update installs a kernel at most once a day. */
        const val DEFAULT_MAINTENANCE_CHECK_INTERVAL = 12 * 60 * 60
    }
}
