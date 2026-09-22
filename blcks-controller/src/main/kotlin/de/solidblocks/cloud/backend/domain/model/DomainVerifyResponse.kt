package de.solidblocks.cloud.backend.domain.model

import de.solidblocks.cloud.backend.dns.DnsCheckStatus
import de.solidblocks.cloud.backend.dns.DnsRecordCheck
import de.solidblocks.cloud.backend.dns.DnsRecordType
import java.time.Instant

enum class DnsEntryType { A, AAAA, TXT }

enum class DnsEntryHealth { OK, MISSING, MISMATCH }

data class DnsEntryResponse(
    val type: DnsEntryType,
    /** The name the record is set on: the domain itself, or the verification label below it. */
    val name: String,
    val expectedValue: String,
    val health: DnsEntryHealth,
    /** The values the name currently resolves to for this type, empty when it has no such record. */
    val actualValues: List<String>,
)

/**
 * The records a domain needs, and where it stands. The TXT entry proves control of the name and
 * moves the domain to verified; the address entries make it reachable, and feed its health.
 */
data class DomainVerifyResponse(
    /** When the account proved control of the name; null while the domain is pending. */
    val verified: Instant?,
    val entries: List<DnsEntryResponse>,
)

fun DnsRecordCheck.toResponse() =
    DnsEntryResponse(
        type =
            when (type) {
                DnsRecordType.A -> DnsEntryType.A
                DnsRecordType.AAAA -> DnsEntryType.AAAA
                DnsRecordType.TXT -> DnsEntryType.TXT
            },
        name = name,
        expectedValue = expectedValue,
        health =
            when (status) {
                DnsCheckStatus.OK -> DnsEntryHealth.OK
                DnsCheckStatus.MISSING -> DnsEntryHealth.MISSING
                DnsCheckStatus.MISMATCH -> DnsEntryHealth.MISMATCH
            },
        actualValues = actualValues,
    )
