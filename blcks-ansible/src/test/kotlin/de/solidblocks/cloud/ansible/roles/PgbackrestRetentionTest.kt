package de.solidblocks.cloud.ansible.roles

import de.solidblocks.base.schedule.Schedule
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.ints.shouldBeGreaterThanOrEqual
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.LocalTime
import kotlin.time.DurationUnit
import io.kotest.matchers.doubles.shouldBeGreaterThanOrEqual as shouldBeAtLeastDays

class PgbackrestRetentionTest {
    private val weekly = Schedule.Weekly(DayOfWeek.SUNDAY, LocalTime.of(2, 0))
    private val daily = Schedule.Daily(LocalTime.of(2, 0))

    @Test
    fun `the oldest retained full backup is always at least as old as the window`() {
        (PgbackrestRetention.MIN_RECOVERY_WINDOW_DAYS..PgbackrestRetention.MAX_RECOVERY_WINDOW_DAYS).forEach { window ->
            listOf(weekly to 7, daily to 1).forEach { (schedule, intervalDays) ->
                val oldestFullAgeDays = (PgbackrestRetention(window).fullCount(schedule) - 1) * intervalDays

                oldestFullAgeDays shouldBeGreaterThanOrEqual window
            }
        }
    }

    @Test
    fun `a week of window is two weekly full backups`() {
        PgbackrestRetention(7).fullCount(weekly) shouldBe 2
    }

    @Test
    fun `a month of window is six weekly full backups`() {
        PgbackrestRetention(30).fullCount(weekly) shouldBe 6
    }

    @Test
    fun `the default schedule reaches back over the whole window`() {
        val defaultFull =
            PgbackrestS3Config(bucket = "b", key = "k", keySecret = "s", cipherPass = "p").fullSchedule

        (PgbackrestRetention.MIN_RECOVERY_WINDOW_DAYS..PgbackrestRetention.MAX_RECOVERY_WINDOW_DAYS).forEach { window ->
            val retention = PgbackrestRetention(window)
            val intervalDays = defaultFull.interval.toDouble(DurationUnit.DAYS)
            val oldestFullAgeDays = (retention.fullCount(defaultFull) - 1) * intervalDays

            oldestFullAgeDays shouldBeAtLeastDays window.toDouble()
            retention.archiveCount(defaultFull) shouldBe retention.fullCount(defaultFull)
        }
    }

    @Test
    fun `a shorter full backup interval needs more full backups for the same window`() {
        PgbackrestRetention(7).fullCount(daily) shouldBe 8
    }

    @Test
    fun `WAL is kept for every retained full backup`() {
        listOf(weekly, daily).forEach { schedule ->
            (PgbackrestRetention.MIN_RECOVERY_WINDOW_DAYS..PgbackrestRetention.MAX_RECOVERY_WINDOW_DAYS).forEach { window ->
                val retention = PgbackrestRetention(window)

                retention.archiveCount(schedule) shouldBe retention.fullCount(schedule)
            }
        }
    }

    @Test
    fun `differentials are capped rather than scaled with the window`() {
        PgbackrestRetention(7).diffCount() shouldBe 8
        PgbackrestRetention(13).diffCount() shouldBe 14
        PgbackrestRetention(30).diffCount() shouldBe PgbackrestRetention.MAX_DIFF_COUNT
    }

    @Test
    fun `a window outside the bounds is refused`() {
        shouldThrow<IllegalArgumentException> {
            PgbackrestRetention(PgbackrestRetention.MIN_RECOVERY_WINDOW_DAYS - 1)
        }
        shouldThrow<IllegalArgumentException> {
            PgbackrestRetention(PgbackrestRetention.MAX_RECOVERY_WINDOW_DAYS + 1)
        }
    }

    @Test
    fun `an instance nobody chose a window for keeps a week`() {
        PgbackrestRetention().recoveryWindowDays shouldBe 7
    }
}
