package de.solidblocks.syft.diff

import de.solidblocks.syft.Purl
import de.solidblocks.syft.Sbom
import de.solidblocks.syft.SbomFormat
import de.solidblocks.syft.cyclonedx.CycloneDxBom
import de.solidblocks.syft.cyclonedx.CycloneDxComponent
import de.solidblocks.syft.cyclonedx.CycloneDxComponentType
import de.solidblocks.syft.spdx.SpdxDocument
import de.solidblocks.syft.spdx.SpdxPackage
import java.time.Instant

/**
 * The name that makes one package the same package in two snapshots.
 *
 * The identity comes from the package URL without its version and without its qualifiers, for
 * example `pkg:deb/ubuntu/accountsservice`. A package without a package URL gets its name, with its
 * group in front where it has one.
 *
 * The qualifiers are left out on purpose: they hold the architecture and the distribution, and an
 * upgrade of the operating system changes them. A package would then look removed and added again.
 * The cost is that two builds of one package for two architectures share an identity, and the diff
 * then reports both of their versions.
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
 * The type holds what both formats have: an identity, a name and a version. Read [purl] where the
 * exact package matters.
 */
data class SbomPackage(
    /** What makes this the same package in a second snapshot. */
    val identity: SbomPackageIdentity,
    /** The name of the package, for example `accountsservice`. */
    val name: String,
    /** The version, or `null` where the producer did not write one. */
    val version: String?,
    /** The package URL, where the document holds one. */
    val purl: Purl? = null,
)

/**
 * What names a snapshot, without its packages.
 *
 * A diff keeps two of these, thus a report says which two snapshots were compared and when each of
 * them was taken.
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
 * The packages of one SBOM, in the form that the diff needs.
 *
 * Read a snapshot out of a parsed document with [of]. A snapshot from an SPDX document and a
 * snapshot from a CycloneDX BOM can be compared with each other, because both hold the same
 * normalized packages.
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
         * Reads a snapshot out of an SPDX document.
         *
         * The packages that [SpdxDocument.describedElements] names are left out: they are the thing
         * that the document is about, and not packages of it. CycloneDX keeps that thing in
         * `metadata.component`, thus the two formats give the same packages for one scan and a
         * snapshot of the one can be compared with a snapshot of the other.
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
         * Reads a snapshot out of a CycloneDX BOM.
         *
         * Components of the type [CycloneDxComponentType.FILE] are left out unless [includeFiles] is
         * true, because Syft writes one of them for every file that it hashed and none of them has a
         * version. The component of the metadata is left out too: it is the thing that the BOM is
         * about, and not a package of it.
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
                purl = purl,
            )

        private fun CycloneDxComponent.toSbomPackage() =
            SbomPackage(
                identity = SbomPackageIdentity.of(purl, group = group, name = name),
                name = name,
                version = version,
                purl = purl,
            )
    }
}
