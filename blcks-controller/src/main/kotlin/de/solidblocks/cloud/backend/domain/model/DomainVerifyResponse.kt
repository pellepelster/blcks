package de.solidblocks.cloud.backend.domain.model

import de.solidblocks.cloud.backend.dns.DnsCheckStatus
import de.solidblocks.cloud.backend.dns.DnsRecordCheck
import de.solidblocks.cloud.backend.dns.DnsRecordType

enum class DnsEntryType { A, AAAA }

enum class DnsEntryHealth { OK, MISSING, MISMATCH }

data class DnsEntryResponse(
    val type: DnsEntryType,
    val expectedValue: String,
    val health: DnsEntryHealth,
    /** The values the domain currently resolves to for this type, empty when it has no such record. */
    val actualValues: List<String>,
)

data class DomainVerifyResponse(
    val entries: List<DnsEntryResponse>,
)

fun DnsRecordCheck.toResponse() =
    DnsEntryResponse(
        type =
            when (type) {
                DnsRecordType.A -> DnsEntryType.A
                DnsRecordType.AAAA -> DnsEntryType.AAAA
            },
        expectedValue = expectedValue,
        health =
            when (status) {
                DnsCheckStatus.OK -> DnsEntryHealth.OK
                DnsCheckStatus.MISSING -> DnsEntryHealth.MISSING
                DnsCheckStatus.MISMATCH -> DnsEntryHealth.MISMATCH
            },
        actualValues = actualValues,
    )
