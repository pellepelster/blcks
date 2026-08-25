package de.solidblocks.base

import org.springframework.boot.context.properties.ConfigurationProperties
import java.net.DatagramSocket
import java.net.InetAddress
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
    val ansibleEventsUrl: String = "http://localhost:8080/api/v1/ansible/events",
) {
    val effectiveIpAddressesV4: List<String> by lazy {
        ipAddressesV4.cleaned().ifEmpty { listOf(primaryIpAddress()) }
    }

    val effectiveIpAddressesV6: List<String> by lazy { ipAddressesV6.cleaned() }

    init {
        require(localAddress.isNotBlank()) { "solidblocks.addresses.local-address must not be blank" }
        require(!URI(localAddress).host.isNullOrBlank()) { "solidblocks.addresses.local-address must be an absolute url" }
    }
}

private fun List<String>.cleaned() = map { it.trim() }.filter { it.isNotEmpty() }

/**
 * The address of the system's primary network interface: connecting a UDP socket
 * sends no packets but selects the interface the default route would use. Falls
 * back to the local host address when there is no route at all.
 */
private fun primaryIpAddress(): String =
    runCatching {
        DatagramSocket().use { socket ->
            socket.connect(InetAddress.getByName("8.8.8.8"), 53)
            socket.localAddress.hostAddress
        }
    }.getOrElse { InetAddress.getLocalHost().hostAddress }
