package de.solidblocks.base.schedule

import java.time.DayOfWeek
import java.time.LocalTime
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

sealed interface Schedule {
    data class Hourly(
        val minute: Int = 0,
    ) : Schedule {
        init {
            require(minute in 0..59) { "minute must be 0..59, was $minute" }
        }
    }

    data class Daily(
        val at: LocalTime = LocalTime.MIDNIGHT,
    ) : Schedule

    data class Weekly(
        val day: DayOfWeek = DayOfWeek.SUNDAY,
        val at: LocalTime = LocalTime.MIDNIGHT,
    ) : Schedule

    data class EveryMinutes(
        val minutes: Int,
    ) : Schedule {
        init {
            require(minutes in 1..30) { "minutes must be 1..30, was $minutes" }
            require(60 % minutes == 0) { "minutes must divide 60, was $minutes" }
        }
    }

    val interval: Duration
        get() =
            when (this) {
                is Hourly -> 1.hours
                is Daily -> 1.days
                is Weekly -> 7.days
                is EveryMinutes -> this.minutes.minutes
            }

    companion object {
        val HOURLY = Hourly()

        val DAILY = Daily()

        val WEEKLY = Weekly()
    }
}
