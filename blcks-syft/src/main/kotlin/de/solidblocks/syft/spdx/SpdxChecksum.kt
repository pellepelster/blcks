package de.solidblocks.syft.spdx

import kotlinx.serialization.Serializable

/**
 * A checksum of a file or a package.
 *
 * A file carries at least a [SpdxChecksumAlgorithm.SHA1] checksum. A package carries checksums only
 * when the producer read its files.
 */
@Serializable
data class SpdxChecksum(
    /** The algorithm that made [checksumValue]. */
    val algorithm: SpdxChecksumAlgorithm,
    /** The hash as lower case hexadecimal. */
    val checksumValue: String,
)

/** Returns the checksum for [algorithm], or `null` if the list does not hold one. */
fun List<SpdxChecksum>.checksum(algorithm: SpdxChecksumAlgorithm) = firstOrNull { it.algorithm == algorithm }
