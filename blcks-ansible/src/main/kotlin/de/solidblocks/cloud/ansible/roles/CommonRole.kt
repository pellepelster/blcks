package de.solidblocks.cloud.ansible.roles

import de.solidblocks.base.schedule.Schedule
import java.time.LocalTime

data class SbomReportConfig(
    val cycloneDxUrl: String,
    val spdxUrl: String,
    val apiToken: String,
    val scanTarget: String = "dir:/",
)

data class CommonRole(
    val autoUpdate: Schedule? = Schedule.Daily(LocalTime.of(6, 0)),
    val sbomReport: SbomReportConfig? = null,
    val needrestart: Boolean = true,
) : TypedRole {
    override val name = "blcks.cloud.common"
    override val vars: Map<String, String> =
        buildMap {
            put("common_unattended_upgrades_enabled", "${autoUpdate != null}")
            autoUpdate?.let {
                put("common_unattended_upgrades_on_calendar", it.onCalendar())
            }
            put("common_needrestart_enabled", "$needrestart")
            put("common_syft_enabled", "${sbomReport != null}")
            sbomReport?.let {
                put("common_syft_cyclonedx_report_endpoint_url", it.cycloneDxUrl)
                put("common_syft_spdx_report_endpoint_url", it.spdxUrl)
                put("common_syft_api_token", it.apiToken)
                put("common_syft_scan_target", it.scanTarget)
            }
        }
}
