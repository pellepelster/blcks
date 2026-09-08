package de.solidblocks.cloud.ansible.roles

import de.solidblocks.base.schedule.Schedule
import io.kotest.matchers.maps.shouldContain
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
        // offset from the full backup: the two share the lock of the repository
        vars shouldContain ("postgres_standalone_pgbackrest_incr_on_calendar" to "*-*-* *:30:00 UTC")
    }

    @Test
    fun `pgbackrest takes other schedules`() {
        val backups =
            pgbackrest().copy(
                fullSchedule = Schedule.Weekly(DayOfWeek.SUNDAY, LocalTime.of(1, 0)),
                incrSchedule = Schedule.EveryMinutes(15),
            )
        val vars = PostgresStandaloneRole(id = "db", baseDataDir = "/data", password = "pw", pgbackrest = backups).vars

        vars shouldContain ("postgres_standalone_pgbackrest_full_on_calendar" to "Sun *-*-* 01:00:00 UTC")
        vars shouldContain ("postgres_standalone_pgbackrest_incr_on_calendar" to "*-*-* *:00/15:00 UTC")
    }

    private fun pgbackrest() =
        PgbackrestS3Config(
            bucket = "bucket",
            key = "key",
            keySecret = "secret",
            cipherPass = "passphrase",
        )
}
