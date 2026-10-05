package de.solidblocks.base

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "solidblocks.servers")
class SolidblocksServersConfiguration(
    diffCheckInterval: Int = DEFAULT_DIFF_CHECK_INTERVAL,
    healthCheckInterval: Int = DEFAULT_HEALTH_CHECK_INTERVAL,
    healthCheckFailedInterval: Int = DEFAULT_HEALTH_CHECK_FAILED_INTERVAL,
    val maintenanceCheckInterval: Int = DEFAULT_MAINTENANCE_CHECK_INTERVAL,
    val maintenanceInterval: Int = DEFAULT_MAINTENANCE_INTERVAL,
    val maintenanceRebootTimeout: Int = DEFAULT_MAINTENANCE_REBOOT_TIMEOUT,
    val maintenanceRebootEnabled: Boolean = true,
) : JobConfiguration(diffCheckInterval, healthCheckInterval, healthCheckFailedInterval, "solidblocks.servers") {
    init {
        require(maintenanceCheckInterval > 0) { "solidblocks.servers.maintenance-check-interval must be > 0" }
        require(maintenanceInterval > 0) { "solidblocks.servers.maintenance-interval must be > 0" }
        require(maintenanceRebootTimeout > 0) { "solidblocks.servers.maintenance-reboot-timeout must be > 0" }
    }

    companion object {
        const val DEFAULT_MAINTENANCE_CHECK_INTERVAL = 12 * 60 * 60

        const val DEFAULT_MAINTENANCE_INTERVAL = 5 * 60

        const val DEFAULT_MAINTENANCE_REBOOT_TIMEOUT = 10 * 60
    }
}
