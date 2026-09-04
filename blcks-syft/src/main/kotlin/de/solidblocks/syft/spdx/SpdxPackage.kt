@file:UseSerializers(InstantSerializer::class)

package de.solidblocks.syft.spdx

import de.solidblocks.syft.Cpe
import de.solidblocks.syft.InstantSerializer
import de.solidblocks.syft.Purl
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import java.time.Instant

/**
 * A package in an SPDX document.
 *
 * A package is anything that is shipped as a unit: a distribution package, a library, an archive or
 * a container image. Syft writes one package for every thing that a cataloger found, and it puts the
 * purl and the CPE names into [externalRefs].
 */
@Serializable
data class SpdxPackage(
    /** The identifier of the package in its document. */
    @SerialName("SPDXID") override val spdxId: SpdxRef,
    /** The name of the package, for example `accountsservice`. */
    override val name: String,
    /** The place the package was downloaded from. */
    val downloadLocation: SpdxDownloadLocation,
    /** The version of the package, for example `23.13.9-2ubuntu6.1`. */
    val versionInfo: String? = null,
    /** The file name of the package, if it was shipped as one file. */
    val packageFileName: String? = null,
    /** Who ships the package. */
    val supplier: SpdxActor? = null,
    /** Who wrote the package, if that is not the supplier. */
    val originator: SpdxActor? = null,
    /** True if the producer read the files of the package. Then [SpdxRelationshipType.CONTAINS] relationships exist. */
    val filesAnalyzed: Boolean = true,
    /** A hash over all files of the package. Only written when [filesAnalyzed] is true. */
    val packageVerificationCode: SpdxPackageVerificationCode? = null,
    /** The checksums of the package. */
    val checksums: List<SpdxChecksum> = emptyList(),
    /** The home page of the package. */
    val homepage: String? = null,
    /** Where the package information was read from. Syft writes the cataloger and the files here. */
    val sourceInfo: String? = null,
    /** The license that the producer concluded. */
    val licenseConcluded: SpdxLicenseExpression? = null,
    /** The licenses that the files of the package declare. */
    val licenseInfoFromFiles: List<SpdxLicenseExpression> = emptyList(),
    /** The license that the package itself declares. */
    val licenseDeclared: SpdxLicenseExpression? = null,
    /** Free text about the license fields. */
    val licenseComments: String? = null,
    /** The copyright statement of the package. */
    val copyrightText: SpdxCopyrightText? = null,
    /** A short description of the package. */
    val summary: String? = null,
    /** A long description of the package. */
    val description: String? = null,
    /** Free text about the package. */
    val comment: String? = null,
    /** Identifiers of the package in other systems, for example a purl or a CPE name. */
    val externalRefs: List<SpdxExternalRef> = emptyList(),
    /** Text that a license asks to keep with the package. */
    val attributionTexts: List<String> = emptyList(),
    /** What the package is used for. SPDX 2.3 and later. */
    val primaryPackagePurpose: SpdxPackagePurpose? = null,
    /** When the package was built. */
    val builtDate: Instant? = null,
    /** When the package was released. */
    val releaseDate: Instant? = null,
    /** Until when the package is supported. */
    val validUntilDate: Instant? = null,
    /** The files of the package, if the producer did not use relationships. */
    val hasFiles: List<SpdxRef> = emptyList(),
    /** Annotations about the package. */
    val annotations: List<SpdxAnnotation> = emptyList(),
) : SpdxElement {
    /** The package URL of the package, or `null` if the package has none. */
    val purl: Purl? get() = externalRefs.firstNotNullOfOrNull { it.purl }

    /** The CPE names of the package. A package often has more than one. */
    val cpes: List<Cpe> get() = externalRefs.mapNotNull { it.cpe }
}

/**
 * A hash over all files of a package.
 *
 * The producer sorts the SHA1 checksums of the files, joins them and hashes the result. Files in
 * [packageVerificationCodeExcludedFiles] are left out, because their content depends on the package
 * itself.
 */
@Serializable
data class SpdxPackageVerificationCode(
    /** The hash as lower case hexadecimal. */
    val packageVerificationCodeValue: String,
    /** The files that were left out of the hash. */
    val packageVerificationCodeExcludedFiles: List<String> = emptyList(),
)

/**
 * An identifier of a package in a different system.
 *
 * [referenceCategory] gives the group, [referenceType] gives the system, and [referenceLocator]
 * holds the identifier itself. Read [purl] and [cpe] to get the two identifiers that a vulnerability
 * scanner matches on.
 */
@Serializable
data class SpdxExternalRef(
    /** The group of the reference. */
    val referenceCategory: SpdxReferenceCategory,
    /** The system that the reference points into. */
    val referenceType: SpdxReferenceType,
    /** The identifier in that system. */
    val referenceLocator: String,
    /** Free text about the reference. */
    val comment: String? = null,
) {
    /** The locator as a package URL, or `null` if this reference is not a purl. */
    val purl: Purl?
        get() = if (referenceType == SpdxReferenceType.Purl) Purl.parseOrNull(referenceLocator) else null

    /** The locator as a CPE name, or `null` if this reference is not a CPE name. */
    val cpe: Cpe?
        get() =
            if (referenceType == SpdxReferenceType.Cpe23 || referenceType == SpdxReferenceType.Cpe22) {
                Cpe.parseOrNull(referenceLocator)
            } else {
                null
            }
}
