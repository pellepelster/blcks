package de.solidblocks.cloud.ansible.roles

import de.solidblocks.base.schedule.Schedule
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldEndWith
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.LocalTime

class ScheduleOnCalendarTest {
    @Test
    fun `hourly runs on the hour, or at the minute it was given`() {
        Schedule.HOURLY.onCalendar() shouldBe "*-*-* *:00:00 UTC"
        Schedule.Hourly(minute = 30).onCalendar() shouldBe "*-*-* *:30:00 UTC"
        // a single digit minute is padded: systemd reads 5 as 05, but the expressions of two
        // machines must be the same text, or a role fingerprints differently for the same schedule
        Schedule.Hourly(minute = 5).onCalendar() shouldBe "*-*-* *:05:00 UTC"
    }

    @Test
    fun `daily runs at the same time on every day`() {
        Schedule.DAILY.onCalendar() shouldBe "*-*-* 00:00:00 UTC"
        Schedule.Daily(LocalTime.of(2, 0)).onCalendar() shouldBe "*-*-* 02:00:00 UTC"
        Schedule.Daily(LocalTime.of(6, 7, 8)).onCalendar() shouldBe "*-*-* 06:07:08 UTC"
    }

    @Test
    fun `weekly names the day systemd reads`() {
        Schedule.WEEKLY.onCalendar() shouldBe "Sun *-*-* 00:00:00 UTC"
        Schedule.Weekly(DayOfWeek.MONDAY, LocalTime.of(3, 15)).onCalendar() shouldBe "Mon *-*-* 03:15:00 UTC"
        DayOfWeek.entries.forEach { day ->
            Schedule.Weekly(day).onCalendar() shouldEndWith "*-*-* 00:00:00 UTC"
        }
    }

    @Test
    fun `an interval repeats from the top of the hour`() {
        Schedule.EveryMinutes(15).onCalendar() shouldBe "*-*-* *:00/15:00 UTC"
    }

    /** A timer with no zone in it follows the local time of the machine. */
    @Test
    fun `every schedule names its zone`() {
        listOf(
            Schedule.HOURLY,
            Schedule.DAILY,
            Schedule.WEEKLY,
            Schedule.EveryMinutes(10),
        ).forEach { it.onCalendar() shouldEndWith " UTC" }
    }

    @Test
    fun `a schedule that systemd cannot express is rejected where it is built`() {
        shouldThrow<IllegalArgumentException> { Schedule.Hourly(minute = 60) }
        shouldThrow<IllegalArgumentException> { Schedule.Hourly(minute = -1) }
        // 7 does not divide 60, so the last run of an hour would not be 7 minutes from the first
        // run of the next one
        shouldThrow<IllegalArgumentException> { Schedule.EveryMinutes(7) }
        shouldThrow<IllegalArgumentException> { Schedule.EveryMinutes(0) }
    }
}
