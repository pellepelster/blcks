package de.solidblocks.syft.cyclonedx

import de.solidblocks.syft.spdx.SpdxLicenseId
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonContentPolymorphicSerializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonObject

/**
 * One entry of a `licenses` list.
 *
 * CycloneDX writes either a single license as `{"license": {...}}`, or an SPDX license expression as
 * `{"expression": "..."}`. The two shapes are different things: an expression can join licenses with
 * `AND` and `OR`, a single license cannot. The sealed type keeps them apart.
 *
 * A list must not mix the two shapes, but this module reads a mixed list, because it does not
 * validate.
 */
@Serializable(with = CycloneDxLicenseChoiceSerializer::class)
sealed interface CycloneDxLicenseChoice {
    /** A single license. */
    @Serializable
    data class Single(
        /** The license itself. */
        val license: CycloneDxLicense,
    ) : CycloneDxLicenseChoice

    /** An SPDX license expression, for example `Apache-2.0 OR MIT`. */
    @Serializable
    data class Expression(
        /** The expression. */
        val expression: String,
        /** The identifier of the expression in this BOM. */
        @SerialName("bom-ref") val bomRef: BomRef? = null,
        /** Who decided on the license. */
        val acknowledgement: CycloneDxLicenseAcknowledgement? = null,
    ) : CycloneDxLicenseChoice
}

internal object CycloneDxLicenseChoiceSerializer :
    JsonContentPolymorphicSerializer<CycloneDxLicenseChoice>(CycloneDxLicenseChoice::class) {
    override fun selectDeserializer(element: JsonElement) =
        if (element.jsonObject.containsKey("expression")) {
            CycloneDxLicenseChoice.Expression.serializer()
        } else {
            CycloneDxLicenseChoice.Single.serializer()
        }
}

/**
 * A single license of a component or of the BOM.
 *
 * The specification asks for exactly one of [id] and [name]: [id] where the license is in the SPDX
 * license list, [name] where it is not. Read [identifier] to get whichever the BOM holds.
 */
@Serializable
data class CycloneDxLicense(
    /** The SPDX identifier of the license, for example `MIT`. */
    val id: SpdxLicenseId? = null,
    /** The name of the license, where it has no SPDX identifier. */
    val name: String? = null,
    /** The identifier of the license in this BOM. */
    @SerialName("bom-ref") val bomRef: BomRef? = null,
    /** Who decided on the license. */
    val acknowledgement: CycloneDxLicenseAcknowledgement? = null,
    /** The license text, written into the BOM. */
    val text: CycloneDxAttachment? = null,
    /** The page that holds the license text. */
    val url: String? = null,
    /** Name and value pairs about the license. */
    val properties: List<CycloneDxProperty> = emptyList(),
) {
    /** The SPDX identifier, or the name where there is no identifier. */
    val identifier: String? get() = id?.value ?: name
}
