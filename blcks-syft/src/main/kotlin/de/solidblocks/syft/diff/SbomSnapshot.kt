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

data class SbomPackage(
    val identity: SbomPackageIdentity,
    val name: String,
    val version: String?,
    val reference: String? = null,
    val purl: Purl? = null,
    val cpes: List<Cpe> = emptyList(),
    val kind: SbomPackageKind? = null,
    val supplier: String? = null,
    val author: String? = null,
    val licenses: List<String> = emptyList(),
    val copyright: String? = null,
    val description: String? = null,
    val homepage: String? = null,
    val downloadLocation: String? = null,
    val checksums: Map<SbomHashAlgorithm, String> = emptyMap(),
)

data class SbomSnapshotInfo(
    val format: SbomFormat,
    val timestamp: Instant?,
    val name: String?,
    val identifier: String?,
)

data class SbomSnapshot(
    val info: SbomSnapshotInfo,
    val packages: List<SbomPackage>,
) {
    val timestamp: Instant? get() = info.timestamp

    val packagesByIdentity: Map<SbomPackageIdentity, List<SbomPackage>> by lazy { packages.groupBy { it.identity } }

    companion object {
        fun of(sbom: Sbom): SbomSnapshot =
            when (sbom) {
                is Sbom.Spdx -> of(sbom.document)
                is Sbom.CycloneDx -> of(sbom.bom)
            }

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

        private fun String.withoutSentinel() = if (this == "NONE" || this == "NOASSERTION") null else this
    }
}
