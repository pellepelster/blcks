package de.solidblocks.base

import de.solidblocks.base.JobConfiguration.Companion.DEFAULT_DIFF_CHECK_INTERVAL
import de.solidblocks.base.JobConfiguration.Companion.DEFAULT_HEALTH_CHECK_FAILED_INTERVAL
import de.solidblocks.base.JobConfiguration.Companion.DEFAULT_HEALTH_CHECK_INTERVAL
import de.solidblocks.base.schedule.MaintenanceWindowLimits
import org.springframework.boot.context.properties.ConfigurationProperties
import kotlin.time.Duration.Companion.minutes

@ConfigurationProperties(prefix = "solidblocks.environments")
class SolidblocksEnvironmentsConfiguration(
    diffCheckInterval: Int = DEFAULT_DIFF_CHECK_INTERVAL,
    healthCheckInterval: Int = DEFAULT_HEALTH_CHECK_INTERVAL,
    healthCheckFailedInterval: Int = DEFAULT_HEALTH_CHECK_FAILED_INTERVAL,
    /** Minutes a maintenance window of an environment lasts at least. */
    maintenanceWindowMinMinutes: Int = DEFAULT_MAINTENANCE_WINDOW_MIN_MINUTES,
    /** Minutes a maintenance window of an environment lasts at most; below 24 hours. */
    maintenanceWindowMaxMinutes: Int = DEFAULT_MAINTENANCE_WINDOW_MAX_MINUTES,
    /** A maintenance window starts and ends on a multiple of this many minutes; divides 60. */
    maintenanceWindowStepMinutes: Int = DEFAULT_MAINTENANCE_WINDOW_STEP_MINUTES,
) : JobConfiguration(diffCheckInterval, healthCheckInterval, healthCheckFailedInterval, "solidblocks.environments") {
    /** The bounds a maintenance window is checked against when it is written. */
    val maintenanceWindowLimits: MaintenanceWindowLimits =
        try {
            MaintenanceWindowLimits(
                minDuration = maintenanceWindowMinMinutes.minutes,
                maxDuration = maintenanceWindowMaxMinutes.minutes,
                stepMinutes = maintenanceWindowStepMinutes,
            )
        } catch (e: IllegalArgumentException) {
            throw IllegalArgumentException("solidblocks.environments.maintenance-window-*: ${e.message}", e)
        }

    companion object {
        /** 2 hours: room for a restart and for a server that comes back slowly. */
        const val DEFAULT_MAINTENANCE_WINDOW_MIN_MINUTES = 2 * 60

        /** 4 hours, so a window stays a short, planned disruption. */
        const val DEFAULT_MAINTENANCE_WINDOW_MAX_MINUTES = 4 * 60

        const val DEFAULT_MAINTENANCE_WINDOW_STEP_MINUTES = 15
    }
}
