package de.solidblocks.cloud.ansible.roles

import de.solidblocks.base.schedule.Schedule
import java.time.LocalTime

/**
 * Where a server reports what it has installed, as an SBOM.
 *
 * The server reports in both formats, because they say different things about the same packages.
 * Both go to the controller with the api secret of the server, under the `Server` scheme
 * `ServerApiTokenAuthenticationFilter` reads.
 *
 * @param cycloneDxUrl where the CycloneDX document is posted.
 * @param spdxUrl where the SPDX document is posted.
 * @param apiToken the api token of the server (`<resourceId>:<secret>`), sent as
 *   `Authorization: Server <token>`.
 * @param scanTarget what syft reads, in the source syntax of syft. The whole disk by default: the
 *   package database names the packages, but the distribution comes from `/etc/os-release` and the
 *   license from `/usr/share/doc`. The report script leaves the pseudo filesystems and the file
 *   catalogers out, which keeps this at seconds. `dir:/var/lib/dpkg` reads the package database
 *   alone, for a server where even that walk is too much.
 */
data class SbomReportConfig(
    val cycloneDxUrl: String,
    val spdxUrl: String,
    val apiToken: String,
    val scanTarget: String = "dir:/",
)

/**
 * The base configuration every blcks-managed server gets. The role upgrades the packages on each
 * run of the playbook. Between runs the server keeps itself up to date with unattended-upgrades on
 * the schedule of [autoUpdate], and reports to [sbomReport] after each update.
 */
data class CommonRole(
    /**
     * When unattended-upgrades installs the pending updates, or null for a server that only gets
     * what a run of the playbook brings.
     *
     * The default is the early morning, where a service restart disturbs the fewest users. The role
     * delays each run by a random part of an hour, so the servers do not all reach the mirrors at
     * once. A server never restarts itself; a pending restart waits for the next playbook run.
     */
    val autoUpdate: Schedule? = Schedule.Daily(LocalTime.of(6, 0)),
    /**
     * Where the server reports its SBOM, or null for a server that reports none.
     *
     * The report follows the update rather than a schedule of its own, because an update is what
     * changes the installed packages without a playbook run. A server that installs no updates
     * reports only when asked by hand.
     */
    val sbomReport: SbomReportConfig? = null,
    /**
     * Whether the server gets needrestart, which the controller asks over ssh whether the server
     * runs the kernel it has installed. The role sets it to list only, so it never restarts a
     * service after an update.
     */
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
