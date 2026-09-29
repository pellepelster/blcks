package de.solidblocks.base.schedule

import de.solidblocks.base.ErrorCodes
import de.solidblocks.base.SolidblocksEnvironmentsConfiguration
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

class MaintenanceWindowTest {
    private fun time(
        start: String,
        end: String,
    ) = TimeWindow(LocalTime.parse(start), LocalTime.parse(end))

    private fun at(instant: String) = Instant.parse(instant)

    @Test
    fun `a window that ends before it starts crosses midnight`() {
        time("22:00", "02:00").duration shouldBe 4.hours
        time("22:00", "02:00").crossesMidnight shouldBe true
        time("02:00", "04:30").duration shouldBe 150.minutes
        time("02:00", "04:30").crossesMidnight shouldBe false
    }

    @Test
    fun `a window with the same start and end or with seconds is refused`() {
        shouldThrow<IllegalArgumentException> { time("02:00", "02:00") }
        shouldThrow<IllegalArgumentException> { time("02:00:30", "04:00") }
    }

    /** 2026-10-03 is a Saturday. */
    @Test
    fun `a window is open on the day after it started until it ends`() {
        val window = MaintenanceWindow(Recurrence.Weekly(setOf(DayOfWeek.SATURDAY)), time("22:00", "02:00"))

        window.isOpen(at("2026-10-03T21:59:00Z")) shouldBe false
        window.isOpen(at("2026-10-03T22:00:00Z")) shouldBe true
        window.isOpen(at("2026-10-04T01:59:00Z")) shouldBe true
        window.isOpen(at("2026-10-04T02:00:00Z")) shouldBe false
        // Sunday 22:00 is not a window, the recurrence names Saturday only
        window.isOpen(at("2026-10-04T23:00:00Z")) shouldBe false
    }

    @Test
    fun `the next window is the one open now, or else the next to open`() {
        val window = MaintenanceWindow(Recurrence.Weekly(setOf(DayOfWeek.TUESDAY, DayOfWeek.SATURDAY)), time("22:00", "02:00"))

        // Wednesday 01:00 is inside the Tuesday window
        window.occurrenceAfter(at("2026-09-30T01:00:00Z")) shouldBe
            MaintenanceWindowOccurrence(at("2026-09-29T22:00:00Z"), at("2026-09-30T02:00:00Z"))
        // Wednesday 03:00 is after it, so Saturday is next
        window.occurrenceAfter(at("2026-09-30T03:00:00Z")) shouldBe
            MaintenanceWindowOccurrence(at("2026-10-03T22:00:00Z"), at("2026-10-04T02:00:00Z"))
    }

    @Test
    fun `a daily window opens every day`() {
        val window = MaintenanceWindow(Recurrence.Daily, time("03:00", "05:00"))

        window.occurrenceAfter(at("2026-09-29T06:00:00Z")) shouldBe
            MaintenanceWindowOccurrence(at("2026-09-30T03:00:00Z"), at("2026-09-30T05:00:00Z"))
    }

    @Test
    fun `a weekly recurrence needs a day`() {
        shouldThrow<IllegalArgumentException> { Recurrence.Weekly(emptySet()) }
    }

    @Test
    fun `the last weekday of a month is found in months of every length`() {
        val lastSunday = Recurrence.Monthly(WeekOfMonth.LAST, DayOfWeek.SUNDAY)

        lastSunday.dayIn(2026, 2) shouldBe LocalDate.of(2026, 2, 22)
        lastSunday.dayIn(2026, 4) shouldBe LocalDate.of(2026, 4, 26)
        lastSunday.dayIn(2026, 5) shouldBe LocalDate.of(2026, 5, 31)
        Recurrence.Monthly(WeekOfMonth.FIRST, DayOfWeek.TUESDAY).dayIn(2026, 9) shouldBe LocalDate.of(2026, 9, 1)
        Recurrence.Monthly(WeekOfMonth.FOURTH, DayOfWeek.FRIDAY).dayIn(2026, 10) shouldBe LocalDate.of(2026, 10, 23)
    }

    /** The last Thursday of 2026 is the 31st; its window ends in 2027. */
    @Test
    fun `a monthly window crosses the end of the year`() {
        val window = MaintenanceWindow(Recurrence.Monthly(WeekOfMonth.LAST, DayOfWeek.THURSDAY), time("23:00", "03:00"))

        window.occurrenceAfter(at("2026-12-01T00:00:00Z")) shouldBe
            MaintenanceWindowOccurrence(at("2026-12-31T23:00:00Z"), at("2027-01-01T03:00:00Z"))
        window.isOpen(at("2027-01-01T02:00:00Z")) shouldBe true
        window.occurrenceAfter(at("2027-01-01T04:00:00Z")).start shouldBe at("2027-01-28T23:00:00Z")
    }

    @Test
    fun `an override moves the time and keeps the days`() {
        val window = MaintenanceWindow(Recurrence.Weekly(setOf(DayOfWeek.SUNDAY)), time("02:00", "04:00"))

        window.withTime(null) shouldBe window
        window.withTime(time("20:00", "21:00")) shouldBe
            MaintenanceWindow(Recurrence.Weekly(setOf(DayOfWeek.SUNDAY)), time("20:00", "21:00"))
    }

    @Test
    fun `the limits check duration and step`() {
        val limits = MaintenanceWindowLimits(1.hours, 4.hours, 15)

        limits.validate(time("22:00", "02:00")).shouldBeEmpty()
        limits.validate(time("22:00", "02:15")).single().code shouldBe ErrorCodes.MAX
        limits.validate(time("01:00", "01:30")).single().code shouldBe ErrorCodes.MIN
        limits.validate(time("01:10", "03:00")).single().field shouldBe "start"
    }

    @Test
    fun `limits that cannot be kept are refused`() {
        shouldThrow<IllegalArgumentException> { MaintenanceWindowLimits(2.hours, 1.hours, 15) }
        shouldThrow<IllegalArgumentException> { MaintenanceWindowLimits(1.hours, 24.hours, 15) }
        shouldThrow<IllegalArgumentException> { MaintenanceWindowLimits(1.hours, 2.hours, 7) }
        shouldThrow<IllegalArgumentException> {
            SolidblocksEnvironmentsConfiguration(maintenanceWindowStepMinutes = 7)
        }.message.shouldContain("solidblocks.environments.maintenance-window")
    }
}
