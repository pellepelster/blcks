package de.solidblocks.syft.diff

import de.solidblocks.syft.Cpe
import de.solidblocks.syft.Purl
import de.solidblocks.syft.Sbom
import de.solidblocks.syft.SbomFormat
import de.solidblocks.syft.cyclonedx.CycloneDxBom
import de.solidblocks.syft.cyclonedx.CycloneDxComponent
import de.solidblocks.syft.cyclonedx.CycloneDxComponentType
import de.solidblocks.syft.cyclonedx.CycloneDxExternalReferenceType
import de.solidblocks.syft.cyclonedx.CycloneDxLicenseChoice
import de.solidblocks.syft.cyclonedx.properties
import de.solidblocks.syft.spdx.SpdxCopyrightText
import de.solidblocks.syft.spdx.SpdxDocument
import de.solidblocks.syft.spdx.SpdxDownloadLocation
import de.solidblocks.syft.spdx.SpdxLicenseExpression
import de.solidblocks.syft.spdx.SpdxPackage
import java.time.Instant

/**
 * The name that makes one package the same package in two snapshots.
 *
 * It is the package URL without its version and its qualifiers, for example
 * `pkg:deb/ubuntu/accountsservice`. A package without a package URL gets its name, with its group
 * in front where it has one.
 *
 * The qualifiers hold the architecture and the distribution, which an operating system upgrade
 * changes, so a package would look removed and added again. The cost is that two builds for two
 * architectures share an identity, and the diff reports both versions.
 */
@JvmInline
value class SbomPackageIdentity(
    val value: String,
) : Comparable<SbomPackageIdentity> {
    override fun compareTo(other: SbomPackageIdentity) = value.compareTo(other.value)

    override fun toString() = value

    companion object {
        internal fun of(
            purl: Purl?,
            group: String?,
            name: String,
        ): SbomPackageIdentity {
            if (purl != null) {
                val core = purl.value.substringBefore('?').substringBefore('#')
                return SbomPackageIdentity(core.substringBefore('@'))
            }
            return SbomPackageIdentity(if (group.isNullOrBlank()) name else "$group/$name")
        }
    }
}

/**
 * One package of a snapshot, in the form that the diff needs.
 *
 * The type holds what both formats say about a package, under one name, thus an SPDX package
 * compares with a CycloneDX one. What only one format has is not here: the `syft:` properties and
 * the group of CycloneDX, the build dates and the file licenses of SPDX. Read the format specific
 * document for those.
 *
 * A field is `null` or empty where the document does not hold it. The SPDX sentinels `NONE` and
 * `NOASSERTION` are `null` here.
 *
 * | Field | SPDX | CycloneDX |
 * | --- | --- | --- |
 * | [reference] | `SPDXID` | `bom-ref` |
 * | [name] | `name` | `name` |
 * | [version] | `versionInfo` | `version` |
 * | [purl] | `externalRefs` type `purl` | `purl` |
 * | [cpes] | `externalRefs` category `SECURITY` | `cpe` and the `syft:cpe23` properties |
 * | [kind] | `primaryPackagePurpose` | `type` |
 * | [supplier] | `supplier` | `supplier.name` |
 * | [author] | `originator` | `publisher`, `author` or `authors` |
 * | [licenses] | `licenseDeclared`, `licenseConcluded` | `licenses` |
 * | [copyright] | `copyrightText` | `copyright` |
 * | [description] | `description` or `summary` | `description` |
 * | [homepage] | `homepage` | `externalReferences` type `website` |
 * | [downloadLocation] | `downloadLocation` | `externalReferences` type `distribution` |
 * | [checksums] | `checksums` | `hashes` |
 */
data class SbomPackage(
    /** What makes this the same package in a second snapshot. */
    val identity: SbomPackageIdentity,
    /** The name of the package, for example `accountsservice`. */
    val name: String,
    /** The version, or `null` where the producer did not write one. */
    val version: String?,
    /**
     * The identifier of the package in the document it was read from. It is unique in that
     * document only, and the two formats use different forms, so do not compare it between
     * snapshots. Use it to find the package in its document again.
     */
    val reference: String? = null,
    /** The package URL, where the document holds one. */
    val purl: Purl? = null,
    /** The CPE names of the package, sorted. A package often has more than one. */
    val cpes: List<Cpe> = emptyList(),
    /** What kind of thing the package is. */
    val kind: SbomPackageKind? = null,
    /** Who ships the package. */
    val supplier: String? = null,
    /** Who wrote the package, as `name <email>` where the document holds an email address. */
    val author: String? = null,
    /**
     * The licenses of the package, sorted, without duplicates. A value is an SPDX license
     * identifier such as `MIT`, a license expression such as `MIT OR Apache-2.0`, or the name of a
     * license with no identifier. The declared and the concluded license are joined, because the
     * two formats do not separate them in the same way.
     */
    val licenses: List<String> = emptyList(),
    /** The copyright statement of the package. */
    val copyright: String? = null,
    /** What the package is. */
    val description: String? = null,
    /** The home page of the package. */
    val homepage: String? = null,
    /** Where the package was downloaded from. */
    val downloadLocation: String? = null,
    /** The checksums of the package, by algorithm. Most producers write these only for a file. */
    val checksums: Map<SbomHashAlgorithm, String> = emptyMap(),
)

/**
 * What names a snapshot, without its packages. A diff keeps two, so a report says which snapshots
 * were compared and when each was taken.
 */
data class SbomSnapshotInfo(
    /** The format of the document that the snapshot was read from. */
    val format: SbomFormat,
    /** When the producer wrote the document, or `null` where it wrote no timestamp. */
    val timestamp: Instant?,
    /** What the document is about, for example `/var/lib/dpkg`. */
    val name: String?,
    /** The value that makes the document unique: the SPDX namespace or the CycloneDX serial number. */
    val identifier: String?,
)

/**
 * The packages of one SBOM, in the form that the diff needs. Read one out of a parsed document
 * with [of]. An SPDX snapshot compares with a CycloneDX one, because both hold normalized packages.
 */
data class SbomSnapshot(
    /** What names the snapshot. */
    val info: SbomSnapshotInfo,
    /** The packages, without duplicates. */
    val packages: List<SbomPackage>,
) {
    /** When the producer wrote the document. */
    val timestamp: Instant? get() = info.timestamp

    /** The packages by their identity. One identity can hold more than one version. */
    val packagesByIdentity: Map<SbomPackageIdentity, List<SbomPackage>> by lazy { packages.groupBy { it.identity } }

    companion object {
        /** Reads a snapshot out of a parsed document of either format. */
        fun of(sbom: Sbom): SbomSnapshot =
            when (sbom) {
                is Sbom.Spdx -> of(sbom.document)
                is Sbom.CycloneDx -> of(sbom.bom)
            }

        /**
         * Reads a snapshot out of an SPDX document. The packages [SpdxDocument.describedElements]
         * names are left out: they are what the document is about, not packages of it. CycloneDX
         * keeps that in `metadata.component`, so both formats give the same packages for one scan.
         */
        fun of(document: SpdxDocument): SbomSnapshot {
            val described = document.describedElements.toSet()
            return SbomSnapshot(
                info =
                    SbomSnapshotInfo(
                        format = SbomFormat.SPDX,
                        timestamp = document.creationInfo.created,
                        name = document.name,
                        identifier = document.documentNamespace,
                    ),
                packages =
                    document.packages
                        .filterNot { it.spdxId in described }
                        .map { it.toSbomPackage() }
                        .distinct(),
            )
        }

        /**
         * Reads a snapshot out of a CycloneDX BOM. [CycloneDxComponentType.FILE] components are
         * left out unless [includeFiles] is true: Syft writes one per hashed file and none has a
         * version. The metadata component is left out too, because it is what the BOM is about.
         */
        fun of(
            bom: CycloneDxBom,
            includeFiles: Boolean = false,
        ): SbomSnapshot =
            SbomSnapshot(
                info =
                    SbomSnapshotInfo(
                        format = SbomFormat.CYCLONE_DX,
                        timestamp = bom.metadata?.timestamp?.toInstant(),
                        name = bom.metadata?.component?.name,
                        identifier = bom.serialNumber?.value,
                    ),
                packages =
                    bom.allComponents
                        .filter { includeFiles || it.type != CycloneDxComponentType.FILE }
                        .map { it.toSbomPackage() }
                        .distinct(),
            )

        private fun SpdxPackage.toSbomPackage() =
            SbomPackage(
                identity = SbomPackageIdentity.of(purl, group = null, name = name),
                name = name,
                version = versionInfo,
                reference = spdxId.value,
                purl = purl,
                cpes = cpes.sortedBy { it.value },
                kind = primaryPackagePurpose?.let { SbomPackageKind.of(it) },
                supplier = supplier?.displayName,
                author = originator?.displayName,
                licenses =
                    listOfNotNull(licenseDeclared, licenseConcluded)
                        .filterIsInstance<SpdxLicenseExpression.Expression>()
                        .map { it.raw }
                        .distinct()
                        .sorted(),
                copyright = (copyrightText as? SpdxCopyrightText.Text)?.raw,
                description = description ?: summary,
                homepage = homepage?.withoutSentinel(),
                downloadLocation = (downloadLocation as? SpdxDownloadLocation.Location)?.raw,
                checksums = checksums.associate { SbomHashAlgorithm.of(it.algorithm) to it.checksumValue },
            )

        /**
         * Reads the normalized package of a component. [SbomPackage.cpes] also holds the
         * `syft:cpe23` properties, because CycloneDX has one `cpe` field and Syft writes the other
         * CPE names into properties. A BOM of another producer has only the `cpe` field.
         */
        private fun CycloneDxComponent.toSbomPackage() =
            SbomPackage(
                identity = SbomPackageIdentity.of(purl, group = group, name = name),
                name = name,
                version = version,
                reference = bomRef?.value,
                purl = purl,
                cpes =
                    (listOfNotNull(cpe) + properties.properties("syft:cpe23").mapNotNull { Cpe.parseOrNull(it) })
                        .distinct()
                        .sortedBy { it.value },
                kind = SbomPackageKind.of(type),
                supplier = supplier?.name,
                author = publisher ?: author ?: authors.firstNotNullOfOrNull { it.name },
                licenses =
                    licenses
                        .mapNotNull {
                            when (it) {
                                is CycloneDxLicenseChoice.Single -> it.license.identifier
                                is CycloneDxLicenseChoice.Expression -> it.expression
                            }
                        }.distinct()
                        .sorted(),
                copyright = copyright,
                description = description,
                homepage = externalReferences.firstOrNull { it.type == CycloneDxExternalReferenceType.WEBSITE }?.url,
                downloadLocation =
                    externalReferences
                        .firstOrNull { it.type == CycloneDxExternalReferenceType.DISTRIBUTION }
                        ?.url,
                checksums = hashes.associate { SbomHashAlgorithm.of(it.alg) to it.content },
            )

        /** SPDX puts its two sentinels into free text fields. Neither of them is a value. */
        private fun String.withoutSentinel() = if (this == "NONE" || this == "NOASSERTION") null else this
    }
}
