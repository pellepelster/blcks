package de.solidblocks.syft.spdx

import kotlinx.serialization.Serializable

/**
 * The identifier of an element in an SPDX document, for example
 * `SPDXRef-Package-deb-accountsservice-8bd017b925dc1b31`.
 *
 * An identifier is unique in its document. A relationship can also point to an element of a
 * different document, and then the identifier has the form `DocumentRef-<id>:SPDXRef-<id>`.
 *
 * The two sentinels [NONE] and [NO_ASSERTION] are permitted where a relationship points to no
 * element, thus read [isSentinel] before you use the identifier as a key.
 */
@JvmInline
@Serializable
value class SpdxRef(
    val value: String,
) {
    init {
        require(value.isNotBlank()) { "an SPDX identifier must not be blank" }
    }

    /** True if the identifier is [NONE] or [NO_ASSERTION] and thus points to no element. */
    val isSentinel: Boolean
        get() = this == NONE || this == NO_ASSERTION

    /** True if the identifier points into a different document. */
    val isExternal: Boolean
        get() = value.startsWith("DocumentRef-")

    /** The `DocumentRef-<id>` part of an external identifier, or `null` for a local identifier. */
    val documentRef: String?
        get() = if (isExternal) value.substringBefore(':') else null

    override fun toString() = value

    companion object {
        /** The document itself. Every SPDX document has this element. */
        val DOCUMENT = SpdxRef("SPDXRef-DOCUMENT")

        /** There is no related element. */
        val NONE = SpdxRef("NONE")

        /** The producer makes no statement about the related element. */
        val NO_ASSERTION = SpdxRef("NOASSERTION")
    }
}

/**
 * An SPDX license identifier, for example `MIT` or `AGPL-3.0-only`.
 *
 * The identifier comes from the SPDX license list, or it is a `LicenseRef-<id>` that the document
 * defines in [SpdxDocument.hasExtractedLicensingInfos].
 */
@JvmInline
@Serializable
value class SpdxLicenseId(
    val value: String,
) {
    init {
        require(value.isNotBlank()) { "an SPDX license identifier must not be blank" }
    }

    /** True if the document defines this license itself, instead of the SPDX license list. */
    val isExtracted: Boolean
        get() = value.startsWith("LicenseRef-")

    override fun toString() = value
}

/**
 * The specification version of the document, for example `SPDX-2.3`.
 *
 * The version decides which fields a document is permitted to use. This module reads 2.2 and 2.3.
 */
@JvmInline
@Serializable
value class SpdxVersion(
    val value: String,
) : Comparable<SpdxVersion> {
    init {
        require(value.startsWith(PREFIX)) { "an SPDX version must start with '$PREFIX': $value" }
    }

    /** The first number of the version, `2` for `SPDX-2.3`. */
    val major: Int
        get() = numbers[0]

    /** The second number of the version, `3` for `SPDX-2.3`. */
    val minor: Int
        get() = numbers.getOrElse(1) { 0 }

    private val numbers: List<Int>
        get() =
            value
                .removePrefix(PREFIX)
                .split('.')
                .map { it.toIntOrNull() ?: throw IllegalArgumentException("not an SPDX version: $value") }

    override fun compareTo(other: SpdxVersion) = compareValuesBy(this, other, SpdxVersion::major, SpdxVersion::minor)

    override fun toString() = value

    companion object {
        private const val PREFIX = "SPDX-"

        /** SPDX 2.2. */
        val V2_2 = SpdxVersion("SPDX-2.2")

        /** SPDX 2.3, the version that Syft writes. */
        val V2_3 = SpdxVersion("SPDX-2.3")
    }
}
