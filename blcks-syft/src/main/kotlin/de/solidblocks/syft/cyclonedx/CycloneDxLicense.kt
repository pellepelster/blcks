package de.solidblocks.syft.cyclonedx

import de.solidblocks.syft.spdx.SpdxLicenseId
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonContentPolymorphicSerializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonObject

@Serializable(with = CycloneDxLicenseChoiceSerializer::class)
sealed interface CycloneDxLicenseChoice {
    @Serializable
    data class Single(
        val license: CycloneDxLicense,
    ) : CycloneDxLicenseChoice

    @Serializable
    data class Expression(
        val expression: String,
        @SerialName("bom-ref") val bomRef: BomRef? = null,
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

@Serializable
data class CycloneDxLicense(
    val id: SpdxLicenseId? = null,
    val name: String? = null,
    @SerialName("bom-ref") val bomRef: BomRef? = null,
    val acknowledgement: CycloneDxLicenseAcknowledgement? = null,
    val text: CycloneDxAttachment? = null,
    val url: String? = null,
    val properties: List<CycloneDxProperty> = emptyList(),
) {
    val identifier: String? get() = id?.value ?: name
}
