package de.solidblocks.syft.cyclonedx

import kotlinx.serialization.Serializable
import java.util.UUID

/**
 * The identifier of a component, a service, a vulnerability or a license inside one BOM.
 *
 * A dependency and a composition point to this identifier. The value is unique in the BOM, but it
 * has no meaning outside of it, thus do not keep it as a key between two scans.
 */
@JvmInline
@Serializable
value class BomRef(
    val value: String,
) {
    init {
        require(value.isNotBlank()) { "a bom-ref must not be blank" }
    }

    override fun toString() = value
}

/**
 * The specification version of a BOM, for example `1.7`.
 *
 * The version decides which fields a BOM is permitted to use. The class is a value class and not an
 * enum, because CycloneDX adds a version every few months and a new version must still parse.
 */
@JvmInline
@Serializable
value class CycloneDxSpecVersion(
    val value: String,
) : Comparable<CycloneDxSpecVersion> {
    init {
        require(NUMBERS.matches(value)) { "not a CycloneDX specification version: $value" }
    }

    /** The first number of the version, `1` for `1.7`. */
    val major: Int get() = value.substringBefore('.').toInt()

    /** The second number of the version, `7` for `1.7`. */
    val minor: Int get() = value.substringAfter('.').toInt()

    override fun compareTo(other: CycloneDxSpecVersion) =
        compareValuesBy(this, other, CycloneDxSpecVersion::major, CycloneDxSpecVersion::minor)

    override fun toString() = value

    companion object {
        private val NUMBERS = Regex("""\d+\.\d+""")

        /** CycloneDX 1.4, the first version with vulnerabilities. */
        val V1_4 = CycloneDxSpecVersion("1.4")

        /** CycloneDX 1.5, the first version with the object form of `metadata.tools`. */
        val V1_5 = CycloneDxSpecVersion("1.5")

        /** CycloneDX 1.6. */
        val V1_6 = CycloneDxSpecVersion("1.6")

        /** CycloneDX 1.7, the version that Syft writes. */
        val V1_7 = CycloneDxSpecVersion("1.7")
    }
}

/**
 * The serial number of a BOM, a URN of a UUID such as
 * `urn:uuid:f71c89cb-5754-45b9-8b1f-cbb0f1136441`.
 *
 * The serial number together with [CycloneDxBom.version] names one BOM. A producer writes a new
 * serial number for every scan.
 */
@JvmInline
@Serializable
value class CycloneDxSerialNumber(
    val value: String,
) {
    init {
        require(value.startsWith(PREFIX)) { "a serial number must start with '$PREFIX': $value" }
    }

    /** The serial number as a [UUID]. */
    val uuid: UUID get() = UUID.fromString(value.removePrefix(PREFIX))

    override fun toString() = value

    companion object {
        private const val PREFIX = "urn:uuid:"

        /** Returns the serial number for [uuid]. */
        fun of(uuid: UUID) = CycloneDxSerialNumber("$PREFIX$uuid")
    }
}
