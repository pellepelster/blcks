@file:UseSerializers(InstantSerializer::class)

package de.solidblocks.syft.spdx

import de.solidblocks.syft.Cpe
import de.solidblocks.syft.InstantSerializer
import de.solidblocks.syft.Purl
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import java.time.Instant

@Serializable
data class SpdxPackage(
    @SerialName("SPDXID") override val spdxId: SpdxRef,
    override val name: String,
    val downloadLocation: SpdxDownloadLocation,
    val versionInfo: String? = null,
    val packageFileName: String? = null,
    val supplier: SpdxActor? = null,
    val originator: SpdxActor? = null,
    val filesAnalyzed: Boolean = true,
    val packageVerificationCode: SpdxPackageVerificationCode? = null,
    val checksums: List<SpdxChecksum> = emptyList(),
    val homepage: String? = null,
    val sourceInfo: String? = null,
    val licenseConcluded: SpdxLicenseExpression? = null,
    val licenseInfoFromFiles: List<SpdxLicenseExpression> = emptyList(),
    val licenseDeclared: SpdxLicenseExpression? = null,
    val licenseComments: String? = null,
    val copyrightText: SpdxCopyrightText? = null,
    val summary: String? = null,
    val description: String? = null,
    val comment: String? = null,
    val externalRefs: List<SpdxExternalRef> = emptyList(),
    val attributionTexts: List<String> = emptyList(),
    val primaryPackagePurpose: SpdxPackagePurpose? = null,
    val builtDate: Instant? = null,
    val releaseDate: Instant? = null,
    val validUntilDate: Instant? = null,
    val hasFiles: List<SpdxRef> = emptyList(),
    val annotations: List<SpdxAnnotation> = emptyList(),
) : SpdxElement {
    val purl: Purl? get() = externalRefs.firstNotNullOfOrNull { it.purl }

    val cpes: List<Cpe> get() = externalRefs.mapNotNull { it.cpe }
}

@Serializable
data class SpdxPackageVerificationCode(
    val packageVerificationCodeValue: String,
    val packageVerificationCodeExcludedFiles: List<String> = emptyList(),
)

@Serializable
data class SpdxExternalRef(
    val referenceCategory: SpdxReferenceCategory,
    val referenceType: SpdxReferenceType,
    val referenceLocator: String,
    val comment: String? = null,
) {
    val purl: Purl?
        get() = if (referenceType == SpdxReferenceType.Purl) Purl.parseOrNull(referenceLocator) else null

    val cpe: Cpe?
        get() =
            if (referenceType == SpdxReferenceType.Cpe23 || referenceType == SpdxReferenceType.Cpe22) {
                Cpe.parseOrNull(referenceLocator)
            } else {
                null
            }
}
