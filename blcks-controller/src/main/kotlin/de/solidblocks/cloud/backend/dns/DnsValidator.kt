package de.solidblocks.cloud.backend.dns

import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.stereotype.Component
import java.net.Inet6Address
import java.net.InetAddress
import java.net.UnknownHostException

/** Address record types a domain is checked against: IPv4 as A, IPv6 as AAAA. */
enum class DnsRecordType { A, AAAA }

enum class DnsCheckStatus {
    /** A record of this type exists and carries the expected address. */
    OK,

    /** The domain has no record of this type at all. */
    MISSING,

    /** Records of this type exist, but none of them carries the expected address. */
    MISMATCH,
}

data class DnsRecordCheck(
    val type: DnsRecordType,
    val expectedValue: String,
    val status: DnsCheckStatus,
    /** The addresses the domain currently resolves to for this record type. */
    val actualValues: List<String>,
)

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
     * Checks every expected address against the domain's records of its type: IPv4
     * addresses against the A records, IPv6 addresses against the AAAA records. One
     * check per expected address - that is one DNS record the domain needs.
     */
    fun check(
        domain: String,
        ipAddressesV4: List<String>,
        ipAddressesV6: List<String>,
    ): List<DnsRecordCheck> {
        val resolved = resolve(domain)
        return checks(DnsRecordType.A, ipAddressesV4, resolved) +
            checks(DnsRecordType.AAAA, ipAddressesV6, resolved)
    }

    /**
     * Whether [domain] points at the expected addresses only: it must resolve to at
     * least one address and every resolved address must be an expected one - an
     * extra address pointing elsewhere means traffic only partially reaches us.
     */
    fun pointsTo(
        domain: String,
        ipAddressesV4: List<String>,
        ipAddressesV6: List<String>,
    ): Boolean {
        val expected = (ipAddressesV4 + ipAddressesV6).cleaned().mapNotNull(::parseLiteral).toSet()
        if (expected.isEmpty()) {
            return false
        }

        val resolved = resolve(domain)
        return resolved.isNotEmpty() && resolved.all { it in expected }
    }

    private fun resolve(domain: String): List<InetAddress> =
        try {
            resolver(domain)
        } catch (e: UnknownHostException) {
            logger.info { "domain '$domain' does not resolve" }
            emptyList()
        }

    private fun checks(
        type: DnsRecordType,
        expected: List<String>,
        resolved: List<InetAddress>,
    ): List<DnsRecordCheck> {
        val actual = resolved.filter { recordType(it) == type }
        return expected.cleaned().map { value ->
            // compared as addresses, so the notations of an ipv6 address match
            val parsed = parseLiteral(value)
            val status =
                when {
                    actual.isEmpty() -> DnsCheckStatus.MISSING
                    parsed != null && actual.any { it == parsed } -> DnsCheckStatus.OK
                    else -> DnsCheckStatus.MISMATCH
                }
            DnsRecordCheck(type, value, status, actual.map { it.hostAddress })
        }
    }
}

private fun recordType(address: InetAddress) = if (address is Inet6Address) DnsRecordType.AAAA else DnsRecordType.A

private fun List<String>.cleaned() = map { it.trim() }.filter { it.isNotEmpty() }

/**
 * Parses an ip literal without ever hitting DNS: a value containing a colon is
 * only read as an IPv6 literal, a purely numeric dotted one only as IPv4.
 * Anything else (e.g. a misconfigured host name) yields null and so matches no
 * record.
 */
private fun parseLiteral(value: String): InetAddress? {
    if (!value.contains(':') && !value.matches(Regex("[0-9.]+"))) {
        return null
    }
    return runCatching { InetAddress.getByName(value) }.getOrNull()
}
