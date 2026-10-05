package de.solidblocks.cloud.ansible.roles

import de.solidblocks.base.schedule.Schedule
import java.time.DayOfWeek
import java.time.LocalTime

fun Schedule.onCalendar(): String =
    when (this) {
        is Schedule.Hourly -> "*-*-* *:${twoDigits(minute)}:00 UTC"
        is Schedule.Daily -> "*-*-* ${at.hms()} UTC"
        is Schedule.Weekly -> "${day.systemdName()} *-*-* ${at.hms()} UTC"
        is Schedule.EveryMinutes -> "*-*-* *:00/$minutes:00 UTC"
    }

private fun LocalTime.hms() = "${twoDigits(hour)}:${twoDigits(minute)}:${twoDigits(second)}"

private fun twoDigits(value: Int) = value.toString().padStart(2, '0')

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
