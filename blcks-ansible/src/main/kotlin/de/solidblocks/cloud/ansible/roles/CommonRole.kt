package de.solidblocks.cloud.ansible.roles

import de.solidblocks.base.schedule.Schedule
import java.time.LocalTime

/**
 * The base configuration every blcks-managed machine gets.
 *
 * The role upgrades the packages of the machine on each run of the playbook. Between two runs the
 * machine keeps itself up to date with unattended-upgrades, on the schedule of [autoUpdate].
 */
data class CommonRole(
    /**
     * When unattended-upgrades installs the pending updates, or null for a machine that installs
     * none of its own and only gets what a run of the playbook brings.
     *
     * The default is the early morning, where a restart of a service that an update brings with it
     * disturbs the fewest users. The role delays each run by a random part of an hour, so that the
     * machines do not all reach the mirrors in the same second.
     *
     * The machine never restarts itself for an update. A pending restart waits for the next run of
     * the playbook.
     */
    val autoUpdate: Schedule? = Schedule.Daily(LocalTime.of(6, 0)),
) : TypedRole {
    override val name = "blcks.cloud.common"
    override val vars: Map<String, String> =
        buildMap {
            put("common_unattended_upgrades_enabled", "${autoUpdate != null}")
            autoUpdate?.let {
                put("common_unattended_upgrades_on_calendar", it.onCalendar())
            }
        }
}
