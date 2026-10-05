package de.solidblocks.syft.cyclonedx

import de.solidblocks.syft.Cpe
import de.solidblocks.syft.Purl
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class CycloneDxComponent(
    val type: CycloneDxComponentType,
    val name: String,
    @SerialName("bom-ref") val bomRef: BomRef? = null,
    val version: String? = null,
    val group: String? = null,
    @SerialName("mime-type") val mimeType: String? = null,
    val supplier: CycloneDxOrganization? = null,
    val manufacturer: CycloneDxOrganization? = null,
    val authors: List<CycloneDxContact> = emptyList(),
    val author: String? = null,
    val publisher: String? = null,
    val description: String? = null,
    val scope: CycloneDxComponentScope? = null,
    val hashes: List<CycloneDxHash> = emptyList(),
    val licenses: List<CycloneDxLicenseChoice> = emptyList(),
    val copyright: String? = null,
    val cpe: Cpe? = null,
    val purl: Purl? = null,
    val swid: CycloneDxSwid? = null,
    val modified: Boolean? = null,
    val externalReferences: List<CycloneDxExternalReference> = emptyList(),
    val components: List<CycloneDxComponent> = emptyList(),
    val properties: List<CycloneDxProperty> = emptyList(),
    val tags: List<String> = emptyList(),
) {
    fun flatten(): List<CycloneDxComponent> = listOf(this) + components.flatMap { it.flatten() }

    val singleLicenses: List<CycloneDxLicense>
        get() = licenses.filterIsInstance<CycloneDxLicenseChoice.Single>().map { it.license }
}

@Serializable
data class CycloneDxSwid(
    val tagId: String,
    val name: String,
    val version: String? = null,
    val tagVersion: Int? = null,
    val patch: Boolean? = null,
    val text: CycloneDxAttachment? = null,
    val url: String? = null,
)

@Serializable
data class CycloneDxExternalReference(
    val url: String,
    val type: CycloneDxExternalReferenceType,
    val comment: String? = null,
    val hashes: List<CycloneDxHash> = emptyList(),
)
