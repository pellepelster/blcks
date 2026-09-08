package de.solidblocks.cloud.ansible.roles

import de.solidblocks.base.schedule.Schedule
import java.time.DayOfWeek
import java.time.LocalTime

/**
 * The systemd `OnCalendar` expression of this schedule, as systemd.time(7) defines it. The only
 * place that knows the syntax: a role puts the result in the var its timer reads.
 *
 * The expression always names UTC, because a timer with no zone runs in the machine's local time,
 * so two machines in different timezones would run the job at different moments.
 *
 * A timer this feeds keeps `Persistent=true`, so a machine that was off makes the run up at its
 * next start.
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
 * The day name systemd reads. Written out rather than taken from the jdk's locale data, because
 * what systemd accepts must not change with a locale or a jdk.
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
