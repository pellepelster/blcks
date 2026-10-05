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

data class TimeWindow(
    val start: LocalTime,
    val end: LocalTime,
) {
    init {
        require(start != end) { "start and end must differ, both were $start" }
        require(start.isWholeMinute() && end.isWholeMinute()) { "start and end must be whole minutes, were $start and $end" }
    }

    val duration: Duration
        get() = (end.toSecondOfDay() - start.toSecondOfDay()).mod(SECONDS_PER_DAY).seconds

    val crossesMidnight: Boolean get() = end < start
}

private fun LocalTime.isWholeMinute() = second == 0 && nano == 0

enum class WeekOfMonth {
    FIRST,
    SECOND,
    THIRD,
    FOURTH,
    LAST,
}

sealed interface Recurrence {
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

    data class Monthly(
        val week: WeekOfMonth,
        val day: DayOfWeek,
    ) : Recurrence {
        override fun matches(date: LocalDate) = date == dayIn(date.year, date.monthValue)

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

data class MaintenanceWindowOccurrence(
    val start: Instant,
    val end: Instant,
) {
    operator fun contains(instant: Instant) = !instant.isBefore(start) && instant.isBefore(end)
}

data class MaintenanceWindow(
    val recurrence: Recurrence,
    val time: TimeWindow,
) {
    fun occurrenceOn(date: LocalDate): MaintenanceWindowOccurrence? {
        if (!recurrence.matches(date)) return null
        val start = date.atTime(time.start).toInstant(ZoneOffset.UTC)
        return MaintenanceWindowOccurrence(start, start.plus(time.duration.toJavaDuration()))
    }

    fun isOpen(instant: Instant): Boolean {
        val date = instant.utcDate()
        return listOf(date.minusDays(1), date).any { occurrenceOn(it)?.contains(instant) == true }
    }

    fun occurrenceAfter(instant: Instant): MaintenanceWindowOccurrence {
        val from = instant.utcDate().minusDays(1)
        return (0L..SEARCH_DAYS)
            .asSequence()
            .mapNotNull { occurrenceOn(from.plusDays(it)) }
            .first { it.end.isAfter(instant) }
    }

    fun withTime(override: TimeWindow?) = if (override == null) this else copy(time = override)

    private fun Instant.utcDate(): LocalDate = atOffset(ZoneOffset.UTC).toLocalDate()

    companion object {
        const val SEARCH_DAYS = 40L
    }
}

data class MaintenanceWindowLimits(
    val minDuration: Duration,
    val maxDuration: Duration,
    val stepMinutes: Int,
) {
    init {
        require(minDuration > Duration.ZERO) { "minDuration must be > 0, was $minDuration" }
        require(minDuration <= maxDuration) { "minDuration must be <= maxDuration, was $minDuration > $maxDuration" }
        require(maxDuration < 24.hours) { "maxDuration must be < 24h, was $maxDuration" }
        require(stepMinutes in 1..60 && 60 % stepMinutes == 0) { "stepMinutes must divide 60, was $stepMinutes" }
    }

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
