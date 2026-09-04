package de.solidblocks.cloud.ansible.roles

import de.solidblocks.base.schedule.Schedule
import java.time.DayOfWeek
import java.time.LocalTime

/**
 * The systemd `OnCalendar` expression of this schedule, in the form systemd.time(7) defines.
 *
 * This is the only place that knows the syntax: a role puts the result in the var its timer reads,
 * and nothing else in the code writes a calendar expression.
 *
 * The expression always names UTC, because a timer with no zone in it runs in the local time of
 * the machine. A machine that a provider hands over in a different timezone would otherwise run
 * the job at a different moment than its neighbour, and a timezone change would move every timer
 * on it.
 *
 * A timer this feeds keeps `Persistent=true`, so a machine that was off at the moment of a run
 * makes it up at the next start instead of losing it.
 */
fun Schedule.onCalendar(): String =
    when (this) {
        is Schedule.Hourly -> "*-*-* *:${twoDigits(minute)}:00 UTC"
        is Schedule.Daily -> "*-*-* ${at.hms()} UTC"
        is Schedule.Weekly -> "${day.systemdName()} *-*-* ${at.hms()} UTC"
        // `00/n` is the systemd repetition: the first run of the hour and every n minutes after it.
        is Schedule.EveryMinutes -> "*-*-* *:00/$minutes:00 UTC"
    }

private fun LocalTime.hms() = "${twoDigits(hour)}:${twoDigits(minute)}:${twoDigits(second)}"

private fun twoDigits(value: Int) = value.toString().padStart(2, '0')

/**
 * The day name systemd reads.
 *
 * Written out rather than taken from the locale data of the jdk: what systemd accepts must not
 * change with the locale of the machine that renders it, or with a jdk that ships different data.
 */
private fun DayOfWeek.systemdName() =
    when (this) {
        DayOfWeek.MONDAY -> "Mon"
        DayOfWeek.TUESDAY -> "Tue"
        DayOfWeek.WEDNESDAY -> "Wed"
        DayOfWeek.THURSDAY -> "Thu"
        DayOfWeek.FRIDAY -> "Fri"
        DayOfWeek.SATURDAY -> "Sat"
        DayOfWeek.SUNDAY -> "Sun"
    }
