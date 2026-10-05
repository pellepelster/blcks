package de.solidblocks.base

import org.springframework.boot.context.properties.ConfigurationProperties
import java.net.URI

@ConfigurationProperties(prefix = "solidblocks.addresses")
data class SolidblocksAddressesConfiguration(
    val ipAddressesV4: List<String> = emptyList(),
    val ipAddressesV6: List<String> = emptyList(),
    val localAddress: String = "http://localhost:8080",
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
            require(!baseAddress.contains("/")) {
                "solidblocks.addresses.base-address must be a host and optional port, without a scheme or path"
            }
        }
    }
}

private fun List<String>.cleaned() = map { it.trim() }.filter { it.isNotEmpty() }
