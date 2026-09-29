package de.solidblocks.base.schedule

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.ErrorMessage
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.temporal.TemporalAdjusters
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration

private const val SECONDS_PER_DAY = 24 * 60 * 60

/**
 * A span of the day, in whole minutes UTC like [Schedule]. An [end] before [start] crosses midnight:
 * the window ends on the day after it started. [start] and [end] are never equal, because that
 * could mean an empty window or a full day.
 */
data class TimeWindow(
    val start: LocalTime,
    val end: LocalTime,
) {
    init {
        require(start != end) { "start and end must differ, both were $start" }
        require(start.isWholeMinute() && end.isWholeMinute()) { "start and end must be whole minutes, were $start and $end" }
    }

    /** From [start] to [end], across midnight when [end] is before [start]. Always > 0 and < 24h. */
    val duration: Duration
        get() = (end.toSecondOfDay() - start.toSecondOfDay()).mod(SECONDS_PER_DAY).seconds

    /** True when the window ends on the day after it started. */
    val crossesMidnight: Boolean get() = end < start
}

private fun LocalTime.isWholeMinute() = second == 0 && nano == 0

/** Which week of a month a [Recurrence.Monthly] window falls into. Every month has each of them. */
enum class WeekOfMonth {
    FIRST,
    SECOND,
    THIRD,
    FOURTH,
    LAST,
}

/**
 * On which days a [MaintenanceWindow] opens. Closed like [Schedule]: the console has one control
 * for each case, and a new case has to be added to it, to the table and to the api.
 */
sealed interface Recurrence {
    /** Whether a window starts on [date]. */
    fun matches(date: LocalDate): Boolean

    data object Daily : Recurrence {
        override fun matches(date: LocalDate) = true
    }

    data class Weekly(
        val days: Set<DayOfWeek>,
    ) : Recurrence {
        init {
            require(days.isNotEmpty()) { "a weekly recurrence needs at least one day" }
        }

        override fun matches(date: LocalDate) = date.dayOfWeek in days
    }

    /** The [week]th [day] of every month, such as the last Sunday. */
    data class Monthly(
        val week: WeekOfMonth,
        val day: DayOfWeek,
    ) : Recurrence {
        override fun matches(date: LocalDate) = date == dayIn(date.year, date.monthValue)

        /** The day of the month [year]-[month] this recurrence names. */
        fun dayIn(
            year: Int,
            month: Int,
        ): LocalDate {
            val first = LocalDate.of(year, month, 1)
            return when (week) {
                WeekOfMonth.LAST -> first.with(TemporalAdjusters.lastInMonth(day))
                else -> first.with(TemporalAdjusters.dayOfWeekInMonth(week.ordinal + 1, day))
            }
        }
    }
}

/** One opening of a [MaintenanceWindow]: from [start], inclusive, to [end], exclusive. */
data class MaintenanceWindowOccurrence(
    val start: Instant,
    val end: Instant,
) {
    operator fun contains(instant: Instant) = !instant.isBefore(start) && instant.isBefore(end)
}

/**
 * When blcks may disrupt the machines of an environment, for example to reboot into a new kernel.
 *
 * A window belongs to the day it starts on: a weekly Saturday window from 22:00 to 02:00 is open
 * from Saturday 22:00 to Sunday 02:00. The same holds at the end of a month or a year.
 */
data class MaintenanceWindow(
    val recurrence: Recurrence,
    val time: TimeWindow,
) {
    /** The window that starts on [date], or null when [recurrence] skips that day. */
    fun occurrenceOn(date: LocalDate): MaintenanceWindowOccurrence? {
        if (!recurrence.matches(date)) return null
        val start = date.atTime(time.start).toInstant(ZoneOffset.UTC)
        return MaintenanceWindowOccurrence(start, start.plus(time.duration.toJavaDuration()))
    }

    /** Whether [instant] is inside a window. A window that started the day before can still be open. */
    fun isOpen(instant: Instant): Boolean {
        val date = instant.utcDate()
        return listOf(date.minusDays(1), date).any { occurrenceOn(it)?.contains(instant) == true }
    }

    /**
     * The window that is open at [instant], or else the next one to open. Always found: every
     * recurrence opens at least once in [SEARCH_DAYS] days in a row.
     */
    fun occurrenceAfter(instant: Instant): MaintenanceWindowOccurrence {
        val from = instant.utcDate().minusDays(1)
        return (0L..SEARCH_DAYS)
            .asSequence()
            .mapNotNull { occurrenceOn(from.plusDays(it)) }
            .first { it.end.isAfter(instant) }
    }

    /**
     * This window with the time of day replaced by [override] when there is one. The recurrence
     * stays: an override (for example of a service) moves the time, not the days.
     */
    fun withTime(override: TimeWindow?) = if (override == null) this else copy(time = override)

    private fun Instant.utcDate(): LocalDate = atOffset(ZoneOffset.UTC).toLocalDate()

    companion object {
        /** Two monthly windows are at most 35 days apart; the search starts one day early. */
        const val SEARCH_DAYS = 40L
    }
}

/**
 * The bounds the [TimeWindow] of a maintenance window has to keep. Checked when a window is
 * written, not when it is read: a tighter bound applies to the next change, and a stored window
 * stays usable.
 */
data class MaintenanceWindowLimits(
    val minDuration: Duration,
    val maxDuration: Duration,
    /** A window starts and ends on a multiple of this many minutes after the full hour. */
    val stepMinutes: Int,
) {
    init {
        require(minDuration > Duration.ZERO) { "minDuration must be > 0, was $minDuration" }
        require(minDuration <= maxDuration) { "minDuration must be <= maxDuration, was $minDuration > $maxDuration" }
        require(maxDuration < 24.hours) { "maxDuration must be < 24h, was $maxDuration" }
        require(stepMinutes in 1..60 && 60 % stepMinutes == 0) { "stepMinutes must divide 60, was $stepMinutes" }
    }

    /** What is wrong with [window], by the fields `start` and `end`; empty when it keeps the limits. */
    fun validate(window: TimeWindow): List<ErrorMessage> =
        buildList {
            if (window.start.minute % stepMinutes != 0) {
                add(ErrorMessage(ErrorCodes.INVALID_VALUE, "start", "the start must be a multiple of $stepMinutes minutes"))
            }
            if (window.end.minute % stepMinutes != 0) {
                add(ErrorMessage(ErrorCodes.INVALID_VALUE, "end", "the end must be a multiple of $stepMinutes minutes"))
            }
            if (window.duration < minDuration) {
                add(ErrorMessage(ErrorCodes.MIN, "end", "the window must be at least $minDuration long"))
            }
            if (window.duration > maxDuration) {
                add(ErrorMessage(ErrorCodes.MAX, "end", "the window must be at most $maxDuration long"))
            }
        }
}
