package de.solidblocks.base

/**
 * How a machine, and the control node of an ansible run, address this controller's api.
 *
 * Every such url is built here from one setting, `solidblocks.addresses.base-address`, so a
 * deployed environment names the api once (or not at all - the root domain answers for it) rather
 * than carrying a full url per endpoint. A url that names a loopback is the failure this replaces:
 * a machine posting to `localhost` posts to itself.
 *
 * It reads both configurations because neither holds the whole answer: the address comes from
 * [SolidblocksAddressesConfiguration], the scheme and the root domain it falls back to from
 * [SolidblocksBaseConfiguration].
 */
class SolidblocksApiAddresses(
    private val baseConfiguration: SolidblocksBaseConfiguration,
    private val addressesConfiguration: SolidblocksAddressesConfiguration,
) {
    /** The configured address, or the api of the root domain when none is set. */
    val baseAddress: String
        get() = addressesConfiguration.baseAddress ?: "api.${baseConfiguration.rootDomain}"

    /** [baseAddress] with the scheme the environment serves, which is plain http only when told so. */
    val apiUrl: String get() = "${baseConfiguration.scheme()}://$baseAddress"

    /** Where the callback plugin of an ansible run posts its events. */
    val ansibleEventsUrl: String get() = "$apiUrl$EVENTS_PATH"

    /** Where the CycloneDX pass of a machine goes. */
    val cycloneDxReportUrl: String get() = "$apiUrl$CYCLONEDX_REPORT_PATH"

    /** Where the SPDX pass of a machine goes. */
    val spdxReportUrl: String get() = "$apiUrl$SPDX_REPORT_PATH"

    /**
     * The paths a machine is authenticated for. They are defined beside the urls that carry them
     * so that the address a machine is given and the path the controller admits cannot drift
     * apart; `ServerApiTokenAuthenticationFilter` guards exactly these.
     */
    companion object {
        const val EVENTS_PATH = "/api/v1/ansible/events"

        const val CYCLONEDX_REPORT_PATH = "/api/v1/syft/reports/cyclonedx"

        const val SPDX_REPORT_PATH = "/api/v1/syft/reports/spdx"
    }
}
