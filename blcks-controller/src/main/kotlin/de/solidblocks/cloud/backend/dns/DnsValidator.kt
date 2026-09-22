package de.solidblocks.cloud.backend.dns

import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.stereotype.Component
import java.net.Inet6Address
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.Hashtable
import javax.naming.NameNotFoundException
import javax.naming.NamingException
import javax.naming.directory.InitialDirContext

enum class DnsRecordType { A, AAAA, TXT }

enum class DnsCheckStatus {
    /** A record of this type exists and carries the expected value. */
    OK,

    /** The name has no record of this type at all. */
    MISSING,

    /** Records of this type exist, but none of them carries the expected value. */
    MISMATCH,
}

/**
 * One expected record and what the name holds instead. [name] is the record's own name: the
 * domain for an address record, and a label below it for the verification TXT record.
 */
data class DnsRecordCheck(
    val type: DnsRecordType,
    val name: String,
    val expectedValue: String,
    val status: DnsCheckStatus,
    val actualValues: List<String>,
)

/**
 * Verifies where a domain points, and what it publishes, via the system resolver. Both lookups
 * are injectable so tests can stub them without real DNS: [resolver] answers the address records
 * of a name, [txtResolver] the strings of its TXT records.
 */
@Component
class DnsValidator(
    private val resolver: (String) -> List<InetAddress> = { InetAddress.getAllByName(it).toList() },
    private val txtResolver: (String) -> List<String> = ::jndiTxtRecords,
) {
    private val logger = KotlinLogging.logger {}

    /**
     * Checks every expected address against the domain's records of its type: IPv4 against the A
     * records, IPv6 against the AAAA records. One check per expected address.
     */
    fun check(
        domain: String,
        ipAddressesV4: List<String>,
        ipAddressesV6: List<String>,
    ): List<DnsRecordCheck> {
        val resolved = resolve(domain)
        return checks(domain, DnsRecordType.A, ipAddressesV4, resolved) +
            checks(domain, DnsRecordType.AAAA, ipAddressesV6, resolved)
    }

    /**
     * Checks that [name] publishes [expectedValue] as one of its TXT strings. Compared whole, so a
     * record that merely contains the value does not pass.
     */
    fun checkTxt(
        name: String,
        expectedValue: String,
    ): DnsRecordCheck {
        val actual = txtRecords(name)
        val status =
            when {
                actual.isEmpty() -> DnsCheckStatus.MISSING
                expectedValue in actual -> DnsCheckStatus.OK
                else -> DnsCheckStatus.MISMATCH
            }
        return DnsRecordCheck(DnsRecordType.TXT, name, expectedValue, status, actual)
    }

    /** Whether [name] publishes [expectedValue] as one of its TXT strings; see [checkTxt]. */
    fun hasTxt(
        name: String,
        expectedValue: String,
    ): Boolean = checkTxt(name, expectedValue).status == DnsCheckStatus.OK

    /**
     * Whether [domain] points at the expected addresses only: it has to resolve to at least one,
     * and every resolved address has to be expected, because an extra one takes part of the traffic
     * elsewhere.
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

    private fun txtRecords(name: String): List<String> =
        try {
            txtResolver(name).map { it.trim() }.filter { it.isNotEmpty() }
        } catch (e: NamingException) {
            logger.info { "txt records of '$name' could not be read: ${e.message}" }
            emptyList()
        }

    private fun checks(
        domain: String,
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
            DnsRecordCheck(type, domain, value, status, actual.map { it.hostAddress })
        }
    }
}

private fun recordType(address: InetAddress) = if (address is Inet6Address) DnsRecordType.AAAA else DnsRecordType.A

private fun List<String>.cleaned() = map { it.trim() }.filter { it.isNotEmpty() }

/**
 * Parses an ip literal without a DNS query: a value with a colon is read as IPv6, a numeric dotted
 * one as IPv4. Anything else gives null and matches no record.
 */
private fun parseLiteral(value: String): InetAddress? {
    if (!value.contains(':') && !value.matches(Regex("[0-9.]+"))) {
        return null
    }
    return runCatching { InetAddress.getByName(value) }.getOrNull()
}

/**
 * The TXT strings of [name] through the JDK's own DNS provider, which asks the system resolver.
 * [InetAddress] answers address records only. A name without records answers an empty list; any
 * other resolver failure raises, and the caller reads that as no record too.
 */
internal fun jndiTxtRecords(name: String): List<String> {
    val environment = Hashtable<String, String>()
    environment["java.naming.factory.initial"] = "com.sun.jndi.dns.DnsContextFactory"

    val context = InitialDirContext(environment)
    try {
        val attribute = context.getAttributes(name, arrayOf("TXT")).get("TXT") ?: return emptyList()
        return attribute.all.toList().map { unquoteTxt(it.toString()) }
    } catch (e: NameNotFoundException) {
        return emptyList()
    } finally {
        context.close()
    }
}

/**
 * A TXT record as the provider renders it: one or more quoted strings, separated by a space, or a
 * bare string when there is one without spaces. The strings are joined, as RFC 7208 reads them.
 */
internal fun unquoteTxt(rendered: String): String {
    val value = rendered.trim()
    if (!value.startsWith('"')) return value

    return Regex("\"((?:[^\"\\\\]|\\\\.)*)\"")
        .findAll(value)
        .joinToString("") { it.groupValues[1].replace("\\\"", "\"").replace("\\\\", "\\") }
}
