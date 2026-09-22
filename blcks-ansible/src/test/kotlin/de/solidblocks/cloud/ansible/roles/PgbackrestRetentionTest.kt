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

/**
 * That a recovery window becomes the pgBackRest counts that deliver it.
 *
 * The counts are the whole point of the type: pgBackRest expires by count, a window is what a
 * reader understands, and only the backup schedule converts one to the other.
 */
class PgbackrestRetentionTest {
    private val weekly = Schedule.Weekly(DayOfWeek.SUNDAY, LocalTime.of(2, 0))
    private val daily = Schedule.Daily(LocalTime.of(2, 0))

    /**
     * The property that matters, stated as the property rather than as a table: the oldest retained
     * full backup has to be at least as old as the window, or the far end of the window is not
     * restorable. A count of n full backups on an interval of i days puts the oldest at (n - 1) * i
     * days.
     */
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

    /**
     * The window is what a tenant chooses, and the counts are derived from it and from the full
     * backup schedule, so the schedule an instance gets by default has to hold the promise on its
     * own. This is what a change of that default is checked against.
     */
    @Test
    fun `the default schedule reaches back over the whole window`() {
        val defaultFull =
            PgbackrestS3Config(bucket = "b", key = "k", keySecret = "s", cipherPass = "p").fullSchedule

        (PgbackrestRetention.MIN_RECOVERY_WINDOW_DAYS..PgbackrestRetention.MAX_RECOVERY_WINDOW_DAYS).forEach { window ->
            val retention = PgbackrestRetention(window)
            val intervalDays = defaultFull.interval.toDouble(DurationUnit.DAYS)
            val oldestFullAgeDays = (retention.fullCount(defaultFull) - 1) * intervalDays

            oldestFullAgeDays shouldBeAtLeastDays window.toDouble()
            // and the WAL that makes the span between them reachable is kept for every one of them
            retention.archiveCount(defaultFull) shouldBe retention.fullCount(defaultFull)
        }
    }

    /** Same window, shorter interval, so more full backups are needed to reach back that far. */
    @Test
    fun `a shorter full backup interval needs more full backups for the same window`() {
        PgbackrestRetention(7).fullCount(daily) shouldBe 8
    }

    /**
     * WAL is what makes the span between two full backups reachable, so it is kept for as many
     * backups as there are full ones. A lower count would keep full backups that restore only to
     * their own moment, which is a different promise from a window.
     */
    @Test
    fun `WAL is kept for every retained full backup`() {
        listOf(weekly, daily).forEach { schedule ->
            (PgbackrestRetention.MIN_RECOVERY_WINDOW_DAYS..PgbackrestRetention.MAX_RECOVERY_WINDOW_DAYS).forEach { window ->
                val retention = PgbackrestRetention(window)

                retention.archiveCount(schedule) shouldBe retention.fullCount(schedule)
            }
        }
    }

    /**
     * Differentials shorten a restore, they do not set the window, so they are capped rather than
     * scaled with it. A differential taken late in a full backup's interval approaches the size of
     * a full one.
     */
    @Test
    fun `differentials are capped rather than scaled with the window`() {
        PgbackrestRetention(7).diffCount() shouldBe 8
        PgbackrestRetention(13).diffCount() shouldBe 14
        PgbackrestRetention(30).diffCount() shouldBe PgbackrestRetention.MAX_DIFF_COUNT
    }

    /**
     * The bounds are enforced on the type, not only where a request is validated, so no caller can
     * build a role that asks pgBackRest for a window nobody agreed to.
     */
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
