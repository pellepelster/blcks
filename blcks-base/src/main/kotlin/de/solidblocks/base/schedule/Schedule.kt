package de.solidblocks.base.schedule

import java.time.DayOfWeek
import java.time.LocalTime
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

/**
 * How often a repeating job runs, and at which moment of that period.
 *
 * The type holds the intent only. What a scheduler reads - a systemd `OnCalendar` expression, a
 * cron line - is rendered where that scheduler is configured, so only the renderer knows the
 * syntax. blcks-ansible has the systemd one, `Schedule.onCalendar()`.
 *
 * All times are UTC, so a machine keeps the moment it was given whatever its local timezone is.
 *
 * The cases are closed: a console shows one control for each, and a `when` on this type names
 * every place a new case has to be added to. Add a case rather than a raw expression in a field.
 */
sealed interface Schedule {
    /** Every hour, at [minute] past the hour. */
    data class Hourly(
        val minute: Int = 0,
    ) : Schedule {
        init {
            require(minute in 0..59) { "minute must be 0..59, was $minute" }
        }
    }

    /** Every day, at [at]. */
    data class Daily(
        val at: LocalTime = LocalTime.MIDNIGHT,
    ) : Schedule

    /** Every week, on [day] at [at]. */
    data class Weekly(
        val day: DayOfWeek = DayOfWeek.SUNDAY,
        val at: LocalTime = LocalTime.MIDNIGHT,
    ) : Schedule

    /**
     * Every [minutes] minutes, counted from the top of the hour. The interval must divide an hour,
     * or the last run of one hour and the first of the next are a different time apart.
     */
    data class EveryMinutes(
        val minutes: Int,
    ) : Schedule {
        init {
            require(minutes in 1..30) { "minutes must be 1..30, was $minutes" }
            require(60 % minutes == 0) { "minutes must divide 60, was $minutes" }
        }
    }

    /**
     * How much time passes between two runs.
     *
     * The moment within the period does not change the period, so only the case matters. A caller
     * that has to size something against a schedule reads this rather than matching the cases
     * again; see `PgbackrestRetention`, which turns a recovery window into a number of backups.
     */
    val interval: Duration
        get() =
            when (this) {
                is Hourly -> 1.hours
                is Daily -> 1.days
                is Weekly -> 7.days
                is EveryMinutes -> this.minutes.minutes
            }

    companion object {
        /** Every hour, on the hour. */
        val HOURLY = Hourly()

        /** Every day, at midnight. */
        val DAILY = Daily()

        /** Every week, on Sunday at midnight. */
        val WEEKLY = Weekly()
    }
}
