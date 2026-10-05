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
    maintenanceWindowMinMinutes: Int = DEFAULT_MAINTENANCE_WINDOW_MIN_MINUTES,
    maintenanceWindowMaxMinutes: Int = DEFAULT_MAINTENANCE_WINDOW_MAX_MINUTES,
    maintenanceWindowStepMinutes: Int = DEFAULT_MAINTENANCE_WINDOW_STEP_MINUTES,
) : JobConfiguration(diffCheckInterval, healthCheckInterval, healthCheckFailedInterval, "solidblocks.environments") {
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
        const val DEFAULT_MAINTENANCE_WINDOW_MIN_MINUTES = 2 * 60

        const val DEFAULT_MAINTENANCE_WINDOW_MAX_MINUTES = 4 * 60

        const val DEFAULT_MAINTENANCE_WINDOW_STEP_MINUTES = 15
    }
}
