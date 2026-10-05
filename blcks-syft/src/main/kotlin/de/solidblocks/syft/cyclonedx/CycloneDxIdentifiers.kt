package de.solidblocks.syft.cyclonedx

import kotlinx.serialization.Serializable
import java.util.UUID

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

@JvmInline
@Serializable
value class CycloneDxSpecVersion(
    val value: String,
) : Comparable<CycloneDxSpecVersion> {
    init {
        require(NUMBERS.matches(value)) { "not a CycloneDX specification version: $value" }
    }

    val major: Int get() = value.substringBefore('.').toInt()

    val minor: Int get() = value.substringAfter('.').toInt()

    override fun compareTo(other: CycloneDxSpecVersion) =
        compareValuesBy(this, other, CycloneDxSpecVersion::major, CycloneDxSpecVersion::minor)

    override fun toString() = value

    companion object {
        private val NUMBERS = Regex("""\d+\.\d+""")

        val V1_4 = CycloneDxSpecVersion("1.4")

        val V1_5 = CycloneDxSpecVersion("1.5")

        val V1_6 = CycloneDxSpecVersion("1.6")

        val V1_7 = CycloneDxSpecVersion("1.7")
    }
}

@JvmInline
@Serializable
value class CycloneDxSerialNumber(
    val value: String,
) {
    init {
        require(value.startsWith(PREFIX)) { "a serial number must start with '$PREFIX': $value" }
    }

    val uuid: UUID get() = UUID.fromString(value.removePrefix(PREFIX))

    override fun toString() = value

    companion object {
        private const val PREFIX = "urn:uuid:"

        fun of(uuid: UUID) = CycloneDxSerialNumber("$PREFIX$uuid")
    }
}
