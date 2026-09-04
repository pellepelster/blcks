package de.solidblocks.base.schedule

import java.time.DayOfWeek
import java.time.LocalTime

/**
 * How often a repeating job runs, and at which moment of that period.
 *
 * The type holds the intent only. What a given scheduler reads - a systemd `OnCalendar`
 * expression, a cron line - is rendered from it where that scheduler is configured, so that only
 * the renderer knows the syntax. blcks-ansible has the systemd one, `Schedule.onCalendar()`.
 *
 * All times are UTC. A machine keeps the moment it was given even when its local timezone is a
 * different one, so two machines of one tenant do not run the same job at two different moments,
 * and a change of the timezone of a machine moves no schedule.
 *
 * The cases are closed on purpose: a console shows one control for each of them, and a `when` on
 * this type tells you each place that a new case must also be added to. Where a schedule that no
 * case can express is necessary, add a case; do not put a raw expression in a field.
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
     * Every [minutes] minutes, counted from the top of the hour.
     *
     * The interval must divide an hour. If it does not, the last run of one hour and the first run
     * of the next hour are a different time apart than all the other runs.
     */
    data class EveryMinutes(
        val minutes: Int,
    ) : Schedule {
        init {
            require(minutes in 1..30) { "minutes must be 1..30, was $minutes" }
            require(60 % minutes == 0) { "minutes must divide 60, was $minutes" }
        }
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
