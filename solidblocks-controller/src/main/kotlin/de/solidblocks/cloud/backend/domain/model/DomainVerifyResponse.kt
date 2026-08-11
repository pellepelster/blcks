package de.solidblocks.cloud.backend.domain.model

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
