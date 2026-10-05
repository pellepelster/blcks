package de.solidblocks.syft.spdx

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class SpdxFile(
    @SerialName("SPDXID") override val spdxId: SpdxRef,
    val fileName: String,
    val checksums: List<SpdxChecksum>,
    val fileTypes: List<SpdxFileType> = emptyList(),
    val licenseConcluded: SpdxLicenseExpression? = null,
    val licenseInfoInFiles: List<SpdxLicenseExpression> = emptyList(),
    val licenseComments: String? = null,
    val copyrightText: SpdxCopyrightText? = null,
    val comment: String? = null,
    val noticeText: String? = null,
    val fileContributors: List<String> = emptyList(),
    val attributionTexts: List<String> = emptyList(),
    val annotations: List<SpdxAnnotation> = emptyList(),
) : SpdxElement {
    override val name: String get() = fileName
}
