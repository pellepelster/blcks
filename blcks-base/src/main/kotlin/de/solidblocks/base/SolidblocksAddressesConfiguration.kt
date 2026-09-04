package de.solidblocks.base

import org.springframework.boot.context.properties.ConfigurationProperties
import java.net.URI

/** Where this controller is reachable, both for the outside world and for the components beside it. */
@ConfigurationProperties(prefix = "solidblocks.addresses")
data class SolidblocksAddressesConfiguration(
    /** IPv4 addresses this controller is reachable at - what customer domains must point to with an A record. */
    val ipAddressesV4: List<String> = emptyList(),
    /** IPv6 addresses (AAAA records); when empty no AAAA record is expected of a domain. */
    val ipAddressesV6: List<String> = emptyList(),
    /** Address other components (e.g. Caddy) use to reach this application. */
    val localAddress: String = "http://localhost:8080",
    /**
     * The host the api is reached at from outside this controller, with a port when it is not the
     * scheme's: `api.example.com`, or `192.168.122.1:41234` for a test. Host only - the scheme
     * comes from [SolidblocksBaseConfiguration.scheme].
     *
     * Null, the default, derives it from the root domain. [SolidblocksApiAddresses] resolves it
     * and builds every url a machine or an ansible run is given from it.
     */
    val baseAddress: String? = null,
) {
    val effectiveIpAddressesV4: List<String> by lazy {
        ipAddressesV4.cleaned().ifEmpty { listOf(primaryIpAddress()) }
    }

    val effectiveIpAddressesV6: List<String> by lazy { ipAddressesV6.cleaned() }

    init {
        require(localAddress.isNotBlank()) { "solidblocks.addresses.local-address must not be blank" }
        require(!URI(localAddress).host.isNullOrBlank()) { "solidblocks.addresses.local-address must be an absolute url" }
        if (baseAddress != null) {
            require(baseAddress.isNotBlank()) { "solidblocks.addresses.base-address must not be blank" }
            // a url pasted in here would otherwise be built into `http://http://...`, which fails
            // only later on the machine that was given it
            require(!baseAddress.contains("/")) {
                "solidblocks.addresses.base-address must be a host and optional port, without a scheme or path"
            }
        }
    }
}

private fun List<String>.cleaned() = map { it.trim() }.filter { it.isNotEmpty() }
