package de.solidblocks.cloud.backend.server.maintenance

import de.solidblocks.base.schedule.MaintenanceWindow
import de.solidblocks.base.schedule.MaintenanceWindowOccurrence
import de.solidblocks.base.schedule.Recurrence
import de.solidblocks.base.schedule.TimeWindow
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.model.servers.ServerStatus
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalTime

class ServerMaintenanceDecisionTest {
    /** Saturday 22:00 to Sunday 02:00; 2026-10-03 is a Saturday. */
    private val saturdayNight =
        MaintenanceWindow(Recurrence.Weekly(setOf(DayOfWeek.SATURDAY)), TimeWindow(LocalTime.of(22, 0), LocalTime.of(2, 0)))

    private val insideWindow = Instant.parse("2026-10-04T00:30:00Z")

    private val needsReboot = ServerMaintenanceResult.Checked(NeedrestartParser.parse("NEEDRESTART-KSTA: 3\n"))
    private val upToDate = ServerMaintenanceResult.Checked(NeedrestartParser.parse("NEEDRESTART-KSTA: 1\n"))

    private fun input(
        enabled: Boolean = true,
        window: MaintenanceWindow? = saturdayNight,
        status: ServerStatus? = ServerStatus.idle,
        health: HealthStatus? = HealthStatus.healthy,
        lastReboot: Instant? = null,
        now: Instant = insideWindow,
    ) = ServerMaintenanceInput(enabled, window, status, health, lastReboot, now, Duration.ofMinutes(10))

    private fun skipReason(
        input: ServerMaintenanceInput,
        check: ServerMaintenanceResult = needsReboot,
    ) = decide(input) { check }.shouldBeInstanceOf<ServerMaintenanceDecision.Skip>().reason

    @Test
    fun `a server that needs a restart is restarted inside its window`() {
        decide(input()) { needsReboot } shouldBe
            ServerMaintenanceDecision.Restart(
                MaintenanceWindowOccurrence(Instant.parse("2026-10-03T22:00:00Z"), Instant.parse("2026-10-04T02:00:00Z")),
                needsReboot,
            )
    }

    @Test
    fun `a server that needs no restart is left alone`() {
        skipReason(input(), upToDate) shouldContain "needs no restart"
        skipReason(input(), ServerMaintenanceResult.NotInstalled) shouldContain "no needrestart"
        skipReason(input(), ServerMaintenanceResult.Failed("down")) shouldContain "failed"
    }

    /** The check runs over ssh, so it is only made when everything else allows a restart. */
    @Test
    fun `the server is not asked when a rule before the check skips`() {
        var asked = false
        val check = {
            asked = true
            needsReboot
        }

        listOf(
            input(enabled = false),
            input(window = null),
            input(status = ServerStatus.working),
            input(health = HealthStatus.unhealthy),
            input(now = Instant.parse("2026-10-04T12:00:00Z")),
        ).forEach { decide(it, check).shouldBeInstanceOf<ServerMaintenanceDecision.Skip>() }

        asked shouldBe false
    }

    @Test
    fun `each rule names why it skips`() {
        skipReason(input(enabled = false)) shouldContain "switched off"
        skipReason(input(window = null)) shouldContain "no maintenance window"
        skipReason(input(status = ServerStatus.pending)) shouldContain "not idle"
        skipReason(input(status = null)) shouldContain "not idle"
        skipReason(input(health = HealthStatus.unknown)) shouldContain "not healthy"
        skipReason(input(now = Instant.parse("2026-10-03T21:59:00Z"))) shouldContain "not open"
    }

    /** 01:55 leaves five minutes, less than the ten a restart may take. */
    @Test
    fun `a restart does not start when the window closes before it could be through`() {
        skipReason(input(now = Instant.parse("2026-10-04T01:55:00Z"))) shouldContain "closes"
        decide(input(now = Instant.parse("2026-10-04T01:50:00Z"))) { needsReboot }
            .shouldBeInstanceOf<ServerMaintenanceDecision.Restart>()
    }

    /** Asked for by hand, a restart runs now: the window rules do not apply, the others do. */
    @Test
    fun `a manual restart needs no window but an idle and healthy server that needs it`() {
        val manual = input(window = null, now = Instant.parse("2026-10-04T12:00:00Z"))

        decide(manual.copy(manual = true)) { needsReboot } shouldBe ServerMaintenanceDecision.Restart(null, needsReboot)
        skipReason(manual) shouldContain "no maintenance window"
        skipReason(manual.copy(manual = true, status = ServerStatus.working)) shouldContain "not idle"
        skipReason(manual.copy(manual = true), upToDate) shouldContain "needs no restart"
        skipReason(manual.copy(manual = true, enabled = false)) shouldContain "switched off"
    }

    @Test
    fun `a server is restarted once a window`() {
        skipReason(input(lastReboot = Instant.parse("2026-10-03T22:10:00Z"))) shouldContain "already restarted"
        // a restart in last week's window does not count
        decide(input(lastReboot = Instant.parse("2026-09-26T22:10:00Z"))) { needsReboot }
            .shouldBeInstanceOf<ServerMaintenanceDecision.Restart>()
    }
}
