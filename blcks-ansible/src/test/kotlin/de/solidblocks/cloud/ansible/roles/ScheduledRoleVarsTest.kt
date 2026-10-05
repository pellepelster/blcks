package de.solidblocks.cloud.ansible.roles

import de.solidblocks.base.schedule.Schedule
import io.kotest.matchers.maps.shouldContain
import io.kotest.matchers.maps.shouldContainKey
import io.kotest.matchers.maps.shouldNotContainKey
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.LocalTime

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
        vars shouldContain ("postgres_standalone_pgbackrest_incr_on_calendar" to "*-*-* *:30:00 UTC")
    }

    @Test
    fun `pgbackrest takes no differential backup unless it is asked for one`() {
        val vars = PostgresStandaloneRole(id = "db", baseDataDir = "/data", password = "pw", pgbackrest = pgbackrest()).vars

        vars shouldContain ("postgres_standalone_pgbackrest_diff_enabled" to "false")
        vars shouldNotContainKey "postgres_standalone_pgbackrest_diff_on_calendar"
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

        val weekly = countsFor(7, Schedule.Weekly(DayOfWeek.SUNDAY, LocalTime.of(2, 0)))
        weekly shouldContain ("postgres_standalone_pgbackrest_retention_full" to "2")
        weekly shouldContain ("postgres_standalone_pgbackrest_retention_archive" to "2")
        weekly shouldContain ("postgres_standalone_pgbackrest_retention_diff" to "8")

        val monthly = countsFor(30, Schedule.Weekly(DayOfWeek.SUNDAY, LocalTime.of(2, 0)))
        monthly shouldContain ("postgres_standalone_pgbackrest_retention_full" to "6")
        monthly shouldContain ("postgres_standalone_pgbackrest_retention_archive" to "6")
        monthly shouldContain ("postgres_standalone_pgbackrest_retention_diff" to "14")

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
