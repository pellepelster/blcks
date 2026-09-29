package de.solidblocks.cloud.backend.environment

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.ErrorMessage
import de.solidblocks.base.SolidblocksEnvironmentsConfiguration
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.schedule.MaintenanceWindow
import de.solidblocks.base.schedule.Recurrence
import de.solidblocks.base.schedule.TimeWindow
import de.solidblocks.cloud.backend.environment.model.EnvironmentMaintenanceWindowResponse
import de.solidblocks.cloud.backend.environment.model.MaintenanceRecurrence
import de.solidblocks.cloud.backend.environment.model.MaintenanceWindowRequest
import de.solidblocks.cloud.backend.environment.model.toApiTime
import de.solidblocks.cloud.backend.environment.model.toResponse
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.backend.server.ServerService
import de.solidblocks.cloud.controller.utils.ValidationErrorsException
import de.solidblocks.cloud.controller.utils.throwIfInvalid
import de.solidblocks.cloud.model.environments.EnvironmentEntity
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.maintenance.MaintenanceWindowWriteResult
import de.solidblocks.cloud.model.maintenance.MaintenanceWindowsRepository
import de.solidblocks.cloud.model.resources.ResourcePermissions
import org.springframework.context.annotation.Lazy
import org.springframework.stereotype.Service
import java.time.Instant
import java.time.LocalTime

private val API_TIME = Regex("^([01][0-9]|2[0-3]):[0-5][0-9]$")

/**
 * Reads and writes the maintenance window of an environment. The window is checked here against
 * [SolidblocksEnvironmentsConfiguration.maintenanceWindowLimits]; the table checks only its shape.
 */
@Service
class EnvironmentMaintenanceWindowService(
    private val environmentService: EnvironmentService,
    private val repository: MaintenanceWindowsRepository,
    private val activityLogService: ActivityLogService,
    private val configuration: SolidblocksEnvironmentsConfiguration,
    // lazy like in EnvironmentService: servers are created into environments
    @Lazy private val serverService: ServerService,
) {
    private val limits get() = configuration.maintenanceWindowLimits

    /** The window of the environment [id] with its next opening after [now]; null when [permissions] cannot see it. */
    fun get(
        id: EnvironmentId,
        permissions: ResourcePermissions,
        now: Instant = Instant.now(),
    ): EnvironmentMaintenanceWindowResponse? {
        environmentService.get(id, permissions) ?: return null
        return response(repository.get(id, permissions), now)
    }

    /** Sets the window of the environment [id]; null when [permissions] cannot see it. */
    fun set(
        id: EnvironmentId,
        request: MaintenanceWindowRequest,
        permissions: ResourcePermissions,
        now: Instant = Instant.now(),
    ): EnvironmentMaintenanceWindowResponse? {
        val environment = environmentService.get(id, permissions) ?: return null
        val window = request.toMaintenanceWindow()
        limits.validate(window.time).throwIfInvalid()

        if (!written(repository.set(id, window, permissions), environment)) return null
        activityLogService.log(
            environment,
            ActivityLogSeverity.info,
            "maintenance window of ${environment.logText()} set to ${window.describe()}",
        )
        // a first window brings the maintenance job to the servers of the environment
        serverService.updateMaintenanceJobs(id)
        return response(window, now)
    }

    /** Removes the window of the environment [id]; false when [permissions] cannot see it. */
    fun remove(
        id: EnvironmentId,
        permissions: ResourcePermissions,
    ): Boolean {
        val environment = environmentService.get(id, permissions) ?: return false
        val had = repository.get(id, permissions) != null

        if (!written(repository.remove(id, permissions), environment)) return false
        if (had) {
            activityLogService.log(environment, ActivityLogSeverity.info, "maintenance window of ${environment.logText()} removed")
        }
        // without a window there is nothing for the maintenance job to do
        serverService.updateMaintenanceJobs(id)
        return true
    }

    private fun written(
        result: MaintenanceWindowWriteResult,
        environment: EnvironmentEntity,
    ) = when (result) {
        MaintenanceWindowWriteResult.Written -> true
        MaintenanceWindowWriteResult.NotFound -> false
        MaintenanceWindowWriteResult.NotActive ->
            throw ValidationErrorsException(
                listOf(
                    ErrorMessage(
                        ErrorCodes.REJECTED,
                        "",
                        "${environment.logText()} is deleted or about to be, its maintenance window does not change any more",
                    ),
                ),
            )
    }

    private fun response(
        window: MaintenanceWindow?,
        now: Instant,
    ) = EnvironmentMaintenanceWindowResponse(
        window = window?.toResponse(),
        limits = limits.toResponse(),
        next = window?.occurrenceAfter(now)?.toResponse(),
    )

    private fun MaintenanceWindow.describe(): String {
        val days =
            when (val recurrence = recurrence) {
                Recurrence.Daily -> "daily"
                is Recurrence.Weekly -> "weekly on ${recurrence.days.sorted().joinToString(", ") { it.name.lowercase() }}"
                is Recurrence.Monthly -> "monthly on the ${recurrence.week.name.lowercase()} ${recurrence.day.name.lowercase()}"
            }
        return "$days ${time.start.toApiTime()}-${time.end.toApiTime()} UTC"
    }
}

/**
 * The domain window this request names, or the reasons it names none, by the request's fields.
 * The limits are checked separately.
 */
internal fun MaintenanceWindowRequest.toMaintenanceWindow(): MaintenanceWindow {
    val errors = mutableListOf<ErrorMessage>()

    fun time(
        field: String,
        value: String,
    ): LocalTime? {
        if (!API_TIME.matches(value)) {
            errors.add(ErrorMessage(ErrorCodes.PATTERN, field, "'$field' must be a time as HH:mm, was '$value'"))
            return null
        }
        return LocalTime.parse(value)
    }

    val start = time("start", start)
    val end = time("end", end)
    if (start != null && start == end) {
        errors.add(ErrorMessage(ErrorCodes.INVALID_VALUE, "end", "the end must differ from the start"))
    }

    val recurrence =
        when (recurrence) {
            MaintenanceRecurrence.daily -> Recurrence.Daily
            MaintenanceRecurrence.weekly ->
                if (days.isNullOrEmpty()) {
                    errors.add(ErrorMessage(ErrorCodes.REQUIRED, "days", "a weekly window needs at least one day"))
                    null
                } else {
                    Recurrence.Weekly(days.toSet())
                }
            MaintenanceRecurrence.monthly -> {
                if (week == null) errors.add(ErrorMessage(ErrorCodes.REQUIRED, "week", "a monthly window needs a week"))
                if (day == null) errors.add(ErrorMessage(ErrorCodes.REQUIRED, "day", "a monthly window needs a day"))
                if (week != null && day != null) Recurrence.Monthly(week, day) else null
            }
        }

    errors.throwIfInvalid()
    return MaintenanceWindow(recurrence!!, TimeWindow(start!!, end!!))
}
