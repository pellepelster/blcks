package de.solidblocks.cloud.backend.dns

import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.stereotype.Component
import java.net.InetAddress
import java.net.UnknownHostException

/**
 * Verifies where a domain points via the system resolver. The resolver is
 * injectable so tests can stub lookups without real DNS.
 */
@Component
class DnsValidator(
    private val resolver: (String) -> List<InetAddress> = { InetAddress.getAllByName(it).toList() },
) {
    private val logger = KotlinLogging.logger {}

    /**
     * Whether [domain] points to [ipAddresses]: it must resolve to at least one
     * address and every resolved address must be in the given list — an extra
     * address pointing elsewhere means traffic only partially reaches us.
     */
    fun pointsTo(
        domain: String,
        ipAddresses: List<String>,
    ): Boolean {
        val expected = ipAddresses.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        if (expected.isEmpty()) {
            return false
        }

        val resolved =
            try {
                resolver(domain).map { it.hostAddress }
            } catch (e: UnknownHostException) {
                logger.info { "domain '$domain' does not resolve" }
                return false
            }

        return resolved.isNotEmpty() && resolved.all { it in expected }
    }
}
