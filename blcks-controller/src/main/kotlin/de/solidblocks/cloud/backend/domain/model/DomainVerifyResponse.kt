package de.solidblocks.cloud.backend.domain.model

import de.solidblocks.cloud.backend.dns.DnsCheckStatus
import de.solidblocks.cloud.backend.dns.DnsRecordCheck
import de.solidblocks.cloud.backend.dns.DnsRecordType
import java.time.Instant

enum class DnsEntryType { A, AAAA, TXT }

enum class DnsEntryHealth { OK, MISSING, MISMATCH }

data class DnsEntryResponse(
    val type: DnsEntryType,
    val name: String,
    val expectedValue: String,
    val health: DnsEntryHealth,
    val actualValues: List<String>,
)

data class DomainVerifyResponse(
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
