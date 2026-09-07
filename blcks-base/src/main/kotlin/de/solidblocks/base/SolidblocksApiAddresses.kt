package de.solidblocks.base

/**
 * How a machine, and the control node of an ansible run, address this controller's api.
 *
 * Every url is built here from one setting, `solidblocks.addresses.base-address`, so a deployed
 * environment names the api once, or not at all when the root domain answers for it. A local one
 * names the controller as it runs and has that turned into an address a vm can reach (see
 * [baseAddress]).
 *
 * Both configurations are read, because neither holds the whole answer: the address comes from
 * [SolidblocksAddressesConfiguration], the scheme and root domain from [SolidblocksBaseConfiguration].
 */
class SolidblocksApiAddresses(
    private val baseConfiguration: SolidblocksBaseConfiguration,
    private val addressesConfiguration: SolidblocksAddressesConfiguration,
) {
    /**
     * The configured address, or the api of the root domain when none is set, with a loopback host
     * replaced by the address another machine reaches this one at.
     *
     * The replacement is the local stack's case, like the log shipper's (see
     * `VictoriaLogsProperties.effectiveIngestUrl`): `localhost:8080` names the developer's machine,
     * and a libvirt vm handed it would post to itself. A routable host is passed on untouched.
     *
     * Computed once, because [primaryIpAddress] opens a socket to read the route.
     */
    val baseAddress: String by lazy {
        (addressesConfiguration.baseAddress ?: "api.${baseConfiguration.rootDomain}").replaceLoopbackAuthority()
    }

    /** [baseAddress] with the scheme the environment serves, which is plain http only when told so. */
    val apiUrl: String get() = "${baseConfiguration.scheme()}://$baseAddress"

    /** Where the callback plugin of an ansible run posts its events. */
    val ansibleEventsUrl: String get() = "$apiUrl$EVENTS_PATH"

    /** Where the CycloneDX pass of a machine goes. */
    val cycloneDxReportUrl: String get() = "$apiUrl$CYCLONEDX_REPORT_PATH"

    /** Where the SPDX pass of a machine goes. */
    val spdxReportUrl: String get() = "$apiUrl$SPDX_REPORT_PATH"

    /**
     * The paths a machine is authenticated for, defined beside the urls that carry them, so the
     * address a machine is given and the path the controller admits cannot drift apart.
     * `ServerApiTokenAuthenticationFilter` guards these.
     */
    companion object {
        const val EVENTS_PATH = "/api/v1/ansible/events"

        const val CYCLONEDX_REPORT_PATH = "/api/v1/syft/reports/cyclonedx"

        const val SPDX_REPORT_PATH = "/api/v1/syft/reports/spdx"
    }
}
