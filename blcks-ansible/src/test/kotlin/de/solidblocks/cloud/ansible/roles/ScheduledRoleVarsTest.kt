package de.solidblocks.cloud.ansible.roles

import de.solidblocks.base.schedule.Schedule
import io.kotest.matchers.maps.shouldContain
import io.kotest.matchers.maps.shouldContainKey
import io.kotest.matchers.maps.shouldNotContainKey
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.LocalTime

/** That the schedule a role is given reaches the var its timer reads. */
class ScheduledRoleVarsTest {
    @Test
    fun `the common role updates itself daily in the early morning`() {
        CommonRole().vars shouldContain ("common_unattended_upgrades_on_calendar" to "*-*-* 06:00:00 UTC")
        CommonRole().vars shouldContain ("common_unattended_upgrades_enabled" to "true")
    }

    @Test
    fun `the common role takes another schedule`() {
        CommonRole(autoUpdate = Schedule.Weekly(DayOfWeek.SATURDAY, LocalTime.of(4, 0))).vars shouldContain
            ("common_unattended_upgrades_on_calendar" to "Sat *-*-* 04:00:00 UTC")
    }

    /** With no schedule the role writes no expression, and the machine installs nothing on its own. */
    @Test
    fun `the common role can update on no schedule at all`() {
        val vars = CommonRole(autoUpdate = null).vars
        vars shouldContain ("common_unattended_upgrades_enabled" to "false")
        vars shouldNotContainKey "common_unattended_upgrades_on_calendar"
    }

    @Test
    fun `a role told another schedule fingerprints differently`() {
        RoleMarkers.of(listOf(CommonRole())) shouldNotBe
            RoleMarkers.of(listOf(CommonRole(autoUpdate = Schedule.DAILY)))
    }

    @Test
    fun `pgbackrest backs up fully by day and incrementally by hour`() {
        val vars = PostgresStandaloneRole(id = "db", baseDataDir = "/data", password = "pw", pgbackrest = pgbackrest()).vars

        vars shouldContain ("postgres_standalone_pgbackrest_full_on_calendar" to "*-*-* 02:00:00 UTC")
        // the two are offset from one another: they share the lock of the repository
        vars shouldContain ("postgres_standalone_pgbackrest_incr_on_calendar" to "*-*-* *:30:00 UTC")
    }

    /**
     * A differential shortens the chain between two full backups, and a daily full backup leaves
     * at most a day of incrementals to replay. The role is told so rather than being left to read
     * a schedule that means nothing.
     */
    @Test
    fun `pgbackrest takes no differential backup unless it is asked for one`() {
        val vars = PostgresStandaloneRole(id = "db", baseDataDir = "/data", password = "pw", pgbackrest = pgbackrest()).vars

        vars shouldContain ("postgres_standalone_pgbackrest_diff_enabled" to "false")
        vars shouldNotContainKey "postgres_standalone_pgbackrest_diff_on_calendar"
        // the count is given either way, so what the role renders does not depend on the flag
        vars shouldContainKey "postgres_standalone_pgbackrest_retention_diff"
    }

    @Test
    fun `pgbackrest takes a differential backup when it is given a schedule`() {
        val backups = pgbackrest().copy(diffSchedule = Schedule.Daily(LocalTime.of(4, 0)))
        val vars = PostgresStandaloneRole(id = "db", baseDataDir = "/data", password = "pw", pgbackrest = backups).vars

        vars shouldContain ("postgres_standalone_pgbackrest_diff_enabled" to "true")
        vars shouldContain ("postgres_standalone_pgbackrest_diff_on_calendar" to "*-*-* 04:00:00 UTC")
    }

    @Test
    fun `pgbackrest takes other schedules`() {
        val backups =
            pgbackrest().copy(
                fullSchedule = Schedule.Weekly(DayOfWeek.SUNDAY, LocalTime.of(1, 0)),
                diffSchedule = Schedule.Daily(LocalTime.of(5, 30)),
                incrSchedule = Schedule.EveryMinutes(15),
            )
        val vars = PostgresStandaloneRole(id = "db", baseDataDir = "/data", password = "pw", pgbackrest = backups).vars

        vars shouldContain ("postgres_standalone_pgbackrest_full_on_calendar" to "Sun *-*-* 01:00:00 UTC")
        vars shouldContain ("postgres_standalone_pgbackrest_diff_on_calendar" to "*-*-* 05:30:00 UTC")
        vars shouldContain ("postgres_standalone_pgbackrest_incr_on_calendar" to "*-*-* *:00/15:00 UTC")
    }

    /**
     * The counts the role is given are derived from the window and the full backup schedule, so a
     * schedule change moves them without anyone restating a count.
     */
    @Test
    fun `pgbackrest retention counts follow the window and the full backup schedule`() {
        fun countsFor(
            windowDays: Int,
            fullSchedule: Schedule,
        ) = PostgresStandaloneRole(
            id = "db",
            baseDataDir = "/data",
            password = "pw",
            pgbackrest =
                pgbackrest().copy(
                    retention = PgbackrestRetention(windowDays),
                    fullSchedule = fullSchedule,
                ),
        ).vars

        // weekly fulls, a week of window: one full to cover the week, one more so the far end of
        // the week is inside the oldest retained full rather than beyond it
        val weekly = countsFor(7, Schedule.Weekly(DayOfWeek.SUNDAY, LocalTime.of(2, 0)))
        weekly shouldContain ("postgres_standalone_pgbackrest_retention_full" to "2")
        weekly shouldContain ("postgres_standalone_pgbackrest_retention_archive" to "2")
        weekly shouldContain ("postgres_standalone_pgbackrest_retention_diff" to "8")

        // a month of window on the same schedule: five weeks of fulls, and the diffs stay capped
        val monthly = countsFor(30, Schedule.Weekly(DayOfWeek.SUNDAY, LocalTime.of(2, 0)))
        monthly shouldContain ("postgres_standalone_pgbackrest_retention_full" to "6")
        monthly shouldContain ("postgres_standalone_pgbackrest_retention_archive" to "6")
        monthly shouldContain ("postgres_standalone_pgbackrest_retention_diff" to "14")

        // the same window on daily fulls needs a full for every day of it
        val daily = countsFor(7, Schedule.Daily(LocalTime.of(2, 0)))
        daily shouldContain ("postgres_standalone_pgbackrest_retention_full" to "8")
    }

    private fun pgbackrest() =
        PgbackrestS3Config(
            bucket = "bucket",
            key = "key",
            keySecret = "secret",
            cipherPass = "passphrase",
        )
}
