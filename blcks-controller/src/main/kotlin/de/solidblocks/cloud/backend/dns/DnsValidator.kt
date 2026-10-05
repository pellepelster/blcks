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
    OK,

    MISSING,

    MISMATCH,
}

data class DnsRecordCheck(
    val type: DnsRecordType,
    val name: String,
    val expectedValue: String,
    val status: DnsCheckStatus,
    val actualValues: List<String>,
)

class DnsLookupException(
    message: String,
) : RuntimeException(message)

@Component
class DnsValidator(
    private val resolver: (String) -> List<InetAddress> = ::addressRecords,
    private val txtResolver: (String) -> List<String> = ::txtRecords,
) {
    private val logger = KotlinLogging.logger {}

    fun check(
        domain: String,
        ipAddressesV4: List<String>,
        ipAddressesV6: List<String>,
    ): List<DnsRecordCheck> {
        val resolved = resolve(domain)
        return checks(domain, DnsRecordType.A, ipAddressesV4, resolved) +
            checks(domain, DnsRecordType.AAAA, ipAddressesV6, resolved)
    }

    fun checkTxt(
        name: String,
        expectedValue: String,
    ): DnsRecordCheck =
        checkTxtOrNull(name, expectedValue)
            ?: DnsRecordCheck(DnsRecordType.TXT, name, expectedValue, DnsCheckStatus.MISSING, emptyList())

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

    fun hasTxt(
        name: String,
        expectedValue: String,
    ): Boolean = checkTxt(name, expectedValue).status == DnsCheckStatus.OK

    fun pointsTo(
        domain: String,
        ipAddressesV4: List<String>,
        ipAddressesV6: List<String>,
    ): Boolean = pointsToOrNull(domain, ipAddressesV4, ipAddressesV6) ?: false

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

    private fun resolve(domain: String): List<InetAddress> = resolveOrNull(domain) ?: emptyList()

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

private fun parseLiteral(value: String): InetAddress? {
    if (!value.contains(':') && !value.matches(Regex("[0-9.]+"))) {
        return null
    }
    return runCatching { InetAddress.getByName(value) }.getOrNull()
}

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
