package de.solidblocks.cloud.backend.environment.model

import de.solidblocks.base.schedule.MaintenanceWindow
import de.solidblocks.base.schedule.MaintenanceWindowLimits
import de.solidblocks.base.schedule.MaintenanceWindowOccurrence
import de.solidblocks.base.schedule.Recurrence
import de.solidblocks.base.schedule.WeekOfMonth
import io.swagger.v3.oas.annotations.media.Schema
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** The cases of [Recurrence], as the api names them. */
@Suppress("ktlint:standard:enum-entry-name-case")
enum class MaintenanceRecurrence {
    daily,
    weekly,
    monthly,
}

/**
 * A maintenance window as the console sends and reads it: flat, so one form holds every case.
 * Which of [days], [week] and [day] count follows from [recurrence]; the others are ignored.
 */
data class MaintenanceWindowRequest(
    val recurrence: MaintenanceRecurrence,
    /** weekly: the days a window starts on, at least one. */
    val days: List<DayOfWeek>? = null,
    /** monthly: which [day] of the month, such as the `LAST` Sunday. */
    val week: WeekOfMonth? = null,
    /** monthly: the day of the week. */
    val day: DayOfWeek? = null,
    @field:Schema(description = "Start of the window, `HH:mm` UTC", example = "22:00")
    val start: String,
    @field:Schema(description = "End of the window, `HH:mm` UTC. Before start, the window ends the next day", example = "02:00")
    val end: String,
)

/** The same shape as [MaintenanceWindowRequest], as it is stored. */
data class MaintenanceWindowResponse(
    val recurrence: MaintenanceRecurrence,
    val days: List<DayOfWeek>?,
    val week: WeekOfMonth?,
    val day: DayOfWeek?,
    @field:Schema(example = "22:00")
    val start: String,
    @field:Schema(example = "02:00")
    val end: String,
)

/** The bounds a window has to keep, so the console can check a window before it sends it. */
data class MaintenanceWindowLimitsResponse(
    val minMinutes: Long,
    val maxMinutes: Long,
    val stepMinutes: Int,
)

data class MaintenanceWindowOccurrenceResponse(
    val start: Instant,
    val end: Instant,
)

/** What the maintenance window tab of an environment reads. */
data class EnvironmentMaintenanceWindowResponse(
    /** The window of the environment; null when it has none. */
    val window: MaintenanceWindowResponse?,
    val limits: MaintenanceWindowLimitsResponse,
    /** The window that is open now, or else the next one; null without a window. */
    val next: MaintenanceWindowOccurrenceResponse?,
)

private val TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm")

fun LocalTime.toApiTime(): String = format(TIME_FORMAT)

fun MaintenanceWindow.toResponse() =
    when (val recurrence = recurrence) {
        Recurrence.Daily ->
            MaintenanceWindowResponse(
                MaintenanceRecurrence.daily,
                null,
                null,
                null,
                time.start.toApiTime(),
                time.end.toApiTime(),
            )
        is Recurrence.Weekly ->
            MaintenanceWindowResponse(
                MaintenanceRecurrence.weekly,
                recurrence.days.sorted(),
                null,
                null,
                time.start.toApiTime(),
                time.end.toApiTime(),
            )
        is Recurrence.Monthly ->
            MaintenanceWindowResponse(
                MaintenanceRecurrence.monthly,
                null,
                recurrence.week,
                recurrence.day,
                time.start.toApiTime(),
                time.end.toApiTime(),
            )
    }

fun MaintenanceWindowLimits.toResponse() =
    MaintenanceWindowLimitsResponse(minDuration.inWholeMinutes, maxDuration.inWholeMinutes, stepMinutes)

fun MaintenanceWindowOccurrence.toResponse() = MaintenanceWindowOccurrenceResponse(start, end)
