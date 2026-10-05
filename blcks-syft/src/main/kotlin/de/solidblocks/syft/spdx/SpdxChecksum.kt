package de.solidblocks.syft.spdx

import kotlinx.serialization.Serializable

@Serializable
data class SpdxChecksum(
    val algorithm: SpdxChecksumAlgorithm,
    val checksumValue: String,
)

fun List<SpdxChecksum>.checksum(algorithm: SpdxChecksumAlgorithm) = firstOrNull { it.algorithm == algorithm }
