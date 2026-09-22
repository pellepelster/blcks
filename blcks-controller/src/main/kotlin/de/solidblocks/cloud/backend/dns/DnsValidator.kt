package de.solidblocks.cloud.backend.dns

import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.stereotype.Component
import org.xbill.DNS.AAAARecord
import org.xbill.DNS.ARecord
import org.xbill.DNS.Lookup
import org.xbill.DNS.TXTRecord
import org.xbill.DNS.TextParseException
import org.xbill.DNS.Type
import java.net.Inet6Address
import java.net.InetAddress
import java.net.UnknownHostException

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

/** A TXT lookup that could not be answered: the resolver failed, or asked to try again. */
class DnsLookupException(
    message: String,
) : RuntimeException(message)

/**
 * Verifies where a domain points, and what it publishes, via the system resolver. Both lookups
 * are injectable so tests can stub them without real DNS: [resolver] answers the address records
 * of a name, [txtResolver] the strings of its TXT records.
 */
@Component
class DnsValidator(
    private val resolver: (String) -> List<InetAddress> = ::addressRecords,
    private val txtResolver: (String) -> List<String> = ::txtRecords,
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
     *
     * A lookup that could not be answered reads as [DnsCheckStatus.MISSING], because the reader is
     * a tenant asking whether the record is there yet. A caller that acts on the answer over and
     * over wants [checkTxtOrNull] instead.
     */
    fun checkTxt(
        name: String,
        expectedValue: String,
    ): DnsRecordCheck =
        checkTxtOrNull(name, expectedValue)
            ?: DnsRecordCheck(DnsRecordType.TXT, name, expectedValue, DnsCheckStatus.MISSING, emptyList())

    /**
     * [checkTxt], with a lookup that could not be answered told apart from a name that publishes
     * nothing: null when the resolver failed or asked to try again.
     *
     * A recurring check needs the difference. Reading a failed lookup as a missing record would
     * report a domain that is set up correctly as broken, every time the resolver hiccups.
     */
    fun checkTxtOrNull(
        name: String,
        expectedValue: String,
    ): DnsRecordCheck? {
        val actual = resolveTxt(name) ?: return null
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
    ): Boolean = pointsToOrNull(domain, ipAddressesV4, ipAddressesV6) ?: false

    /**
     * [pointsTo], with a lookup that could not be answered told apart from a name that points
     * nowhere: null when the resolver failed or asked to try again.
     *
     * A recurring check needs the difference, for the reason [checkTxtOrNull] gives.
     */
    fun pointsToOrNull(
        domain: String,
        ipAddressesV4: List<String>,
        ipAddressesV6: List<String>,
    ): Boolean? {
        val expected = (ipAddressesV4 + ipAddressesV6).cleaned().mapNotNull(::parseLiteral).toSet()
        if (expected.isEmpty()) {
            return false
        }

        val resolved = resolveOrNull(domain) ?: return null
        return resolved.isNotEmpty() && resolved.all { it in expected }
    }

    /** The addresses of [domain], with a lookup that could not be answered read as none. */
    private fun resolve(domain: String): List<InetAddress> = resolveOrNull(domain) ?: emptyList()

    /**
     * The addresses of [domain], or null when the lookup could not be answered at all.
     *
     * A name that does not exist is not a failure: it resolves to nothing, which is an answer. Only
     * a resolver that failed or asked to try again gives null.
     */
    private fun resolveOrNull(domain: String): List<InetAddress>? =
        try {
            resolver(domain)
        } catch (e: DnsLookupException) {
            logger.info { "addresses of '$domain' could not be read: ${e.message}" }
            null
        } catch (e: UnknownHostException) {
            logger.info { "domain '$domain' does not resolve" }
            emptyList()
        }

    /** The TXT strings of [name], or null when the lookup could not be answered at all. */
    private fun resolveTxt(name: String): List<String>? =
        try {
            txtResolver(name).cleaned()
        } catch (e: DnsLookupException) {
            logger.info { "txt records of '$name' could not be read: ${e.message}" }
            null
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
 * The address records of [name] through dnsjava and the system resolver, A and AAAA together.
 *
 * Not [InetAddress.getAllByName], which reports a name that does not exist and a resolver that
 * could not answer as the same [UnknownHostException]: a health check that runs every few minutes
 * has to tell a domain that was taken down from a resolver that hiccuped. CNAME and DNAME chains
 * are followed, as they are by the platform address itself.
 *
 * A name that does not exist, or that has no record of a type, answers nothing for that type; a
 * resolver that fails or asks to try again raises [DnsLookupException].
 */
internal fun addressRecords(name: String): List<InetAddress> = listOf(Type.A, Type.AAAA).flatMap { type -> addressRecords(name, type) }

private fun addressRecords(
    name: String,
    type: Int,
): List<InetAddress> {
    val lookup =
        try {
            Lookup(name, type)
        } catch (e: TextParseException) {
            return emptyList()
        }
    lookup.run()

    return when (lookup.result) {
        Lookup.SUCCESSFUL ->
            lookup.answers.orEmpty().mapNotNull { record ->
                when (record) {
                    is ARecord -> record.address
                    is AAAARecord -> record.address
                    else -> null
                }
            }
        Lookup.HOST_NOT_FOUND, Lookup.TYPE_NOT_FOUND -> emptyList()
        else -> throw DnsLookupException(lookup.errorString)
    }
}

/**
 * The TXT records of [name] through dnsjava and the system resolver, one string per record: a
 * record's character strings are joined, the way RFC 7208 reads them. [InetAddress] answers
 * address records only, which is why this does not go through it. A name without such records
 * answers an empty list; a resolver that fails or asks to try again raises [DnsLookupException].
 */
internal fun txtRecords(name: String): List<String> {
    val lookup =
        try {
            Lookup(name, Type.TXT)
        } catch (e: TextParseException) {
            return emptyList()
        }
    lookup.run()

    return when (lookup.result) {
        Lookup.SUCCESSFUL ->
            lookup.answers
                .orEmpty()
                .filterIsInstance<TXTRecord>()
                .map { record -> record.strings.joinToString("") }
        Lookup.HOST_NOT_FOUND, Lookup.TYPE_NOT_FOUND -> emptyList()
        else -> throw DnsLookupException(lookup.errorString)
    }
}
