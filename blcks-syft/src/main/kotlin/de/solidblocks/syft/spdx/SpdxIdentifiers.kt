package de.solidblocks.syft.spdx

import kotlinx.serialization.Serializable

@JvmInline
@Serializable
value class SpdxRef(
    val value: String,
) {
    init {
        require(value.isNotBlank()) { "an SPDX identifier must not be blank" }
    }

    val isSentinel: Boolean
        get() = this == NONE || this == NO_ASSERTION

    val isExternal: Boolean
        get() = value.startsWith("DocumentRef-")

    val documentRef: String?
        get() = if (isExternal) value.substringBefore(':') else null

    override fun toString() = value

    companion object {
        val DOCUMENT = SpdxRef("SPDXRef-DOCUMENT")

        val NONE = SpdxRef("NONE")

        val NO_ASSERTION = SpdxRef("NOASSERTION")
    }
}

@JvmInline
@Serializable
value class SpdxLicenseId(
    val value: String,
) {
    init {
        require(value.isNotBlank()) { "an SPDX license identifier must not be blank" }
    }

    val isExtracted: Boolean
        get() = value.startsWith("LicenseRef-")

    override fun toString() = value
}

@JvmInline
@Serializable
value class SpdxVersion(
    val value: String,
) : Comparable<SpdxVersion> {
    init {
        require(value.startsWith(PREFIX)) { "an SPDX version must start with '$PREFIX': $value" }
    }

    val major: Int
        get() = numbers[0]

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

        val V2_2 = SpdxVersion("SPDX-2.2")

        val V2_3 = SpdxVersion("SPDX-2.3")
    }
}
