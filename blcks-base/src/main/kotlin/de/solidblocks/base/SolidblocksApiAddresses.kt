package de.solidblocks.base

class SolidblocksApiAddresses(
    private val baseConfiguration: SolidblocksBaseConfiguration,
    private val addressesConfiguration: SolidblocksAddressesConfiguration,
) {
    val baseAddress: String by lazy {
        (addressesConfiguration.baseAddress ?: "api.${baseConfiguration.rootDomain}").replaceLoopbackAuthority()
    }

    val apiUrl: String get() = "${baseConfiguration.scheme()}://$baseAddress"

    val ansibleEventsUrl: String get() = "$apiUrl$EVENTS_PATH"

    val cycloneDxReportUrl: String get() = "$apiUrl$CYCLONEDX_REPORT_PATH"

    val spdxReportUrl: String get() = "$apiUrl$SPDX_REPORT_PATH"

    companion object {
        const val EVENTS_PATH = "/api/v1/ansible/events"

        const val CYCLONEDX_REPORT_PATH = "/api/v1/syft/reports/cyclonedx"

        const val SPDX_REPORT_PATH = "/api/v1/syft/reports/spdx"
    }
}
