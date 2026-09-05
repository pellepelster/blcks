package de.solidblocks.cloud.ansible.roles

import de.solidblocks.base.schedule.Schedule
import java.time.LocalTime

/**
 * Where a machine reports what it has installed, as an SBOM.
 *
 * The machine makes one report in each of the two formats, because the two say different things
 * about the same packages and a reader takes the one it can read. Both go to the controller with
 * the api secret of the server, under the `Server` scheme that
 * `ServerApiTokenAuthenticationFilter` reads.
 *
 * @param cycloneDxUrl where the CycloneDX document is posted.
 * @param spdxUrl where the SPDX document is posted.
 * @param apiToken the api secret of the server, sent as `Authorization: Server <token>`.
 * @param scanTarget what syft reads, in the source syntax of syft. The whole disk by default: the
 *   package database alone names the packages, but the distribution the package URL is built from
 *   is in `/etc/os-release` and the license of a package is in `/usr/share/doc`, so a machine
 *   scanned that way reports packages with neither. The report script leaves the pseudo
 *   filesystems and the file catalogers out, which keeps this at seconds. `dir:/var/lib/dpkg`
 *   reads the package database alone, for a machine where even that walk is too much.
 */
data class SbomReportConfig(
    val cycloneDxUrl: String,
    val spdxUrl: String,
    val apiToken: String,
    val scanTarget: String = "dir:/",
)

/**
 * The base configuration every blcks-managed machine gets.
 *
 * The role upgrades the packages of the machine on each run of the playbook. Between two runs the
 * machine keeps itself up to date with unattended-upgrades, on the schedule of [autoUpdate], and
 * reports what it has installed to [sbomReport] after each of those updates.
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
    /**
     * Where the machine reports its SBOM, or null for a machine that reports none.
     *
     * The report follows the update rather than a schedule of its own: what the machine has
     * installed only changes when something installs it, and an update is what changes it without
     * a run of the playbook. A machine that installs no updates of its own therefore reports only
     * when a report is asked for by hand.
     */
    val sbomReport: SbomReportConfig? = null,
) : TypedRole {
    override val name = "blcks.cloud.common"
    override val vars: Map<String, String> =
        buildMap {
            put("common_unattended_upgrades_enabled", "${autoUpdate != null}")
            autoUpdate?.let {
                put("common_unattended_upgrades_on_calendar", it.onCalendar())
            }
            put("common_syft_enabled", "${sbomReport != null}")
            sbomReport?.let {
                put("common_syft_cyclonedx_report_endpoint_url", it.cycloneDxUrl)
                put("common_syft_spdx_report_endpoint_url", it.spdxUrl)
                put("common_syft_api_token", it.apiToken)
                put("common_syft_scan_target", it.scanTarget)
            }
        }
}
