package de.solidblocks.syft.spdx

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A file in an SPDX document.
 *
 * A file belongs to a package through a [SpdxRelationshipType.CONTAINS] relationship, or through
 * [SpdxPackage.hasFiles]. [name] gives the same value as [fileName], because a relationship points
 * to a file with the same interface as to a package.
 */
@Serializable
data class SpdxFile(
    /** The identifier of the file in its document. */
    @SerialName("SPDXID") override val spdxId: SpdxRef,
    /** The path of the file, relative to the thing that the document is about. */
    val fileName: String,
    /** The checksums of the file. SPDX asks for at least SHA1. */
    val checksums: List<SpdxChecksum>,
    /** The kinds of content of the file. */
    val fileTypes: List<SpdxFileType> = emptyList(),
    /** The license that the producer concluded. */
    val licenseConcluded: SpdxLicenseExpression? = null,
    /** The licenses that the file itself names. */
    val licenseInfoInFiles: List<SpdxLicenseExpression> = emptyList(),
    /** Free text about the license fields. */
    val licenseComments: String? = null,
    /** The copyright statement of the file. */
    val copyrightText: SpdxCopyrightText? = null,
    /** Free text about the file. */
    val comment: String? = null,
    /** The notice text of the file, if it has one. */
    val noticeText: String? = null,
    /** The persons and the organizations that wrote the file. */
    val fileContributors: List<String> = emptyList(),
    /** Text that a license asks to keep with the file. */
    val attributionTexts: List<String> = emptyList(),
    /** Annotations about the file. */
    val annotations: List<SpdxAnnotation> = emptyList(),
) : SpdxElement {
    override val name: String get() = fileName
}
