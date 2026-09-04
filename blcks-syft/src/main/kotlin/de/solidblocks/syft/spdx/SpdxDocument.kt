@file:UseSerializers(InstantSerializer::class)

package de.solidblocks.syft.spdx

import de.solidblocks.syft.InstantSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import java.time.Instant

/**
 * An SPDX document, the root of the SPDX JSON serialization.
 *
 * The document holds the packages, the files and the snippets that the producer found, and the
 * relationships between them. The element that the document is about is the target of a
 * [SpdxRelationshipType.DESCRIBES] relationship from [spdxId], or is named in [documentDescribes].
 *
 * Use [describedElements], [packagesById] and [filesById] to walk the document, because the
 * relationships hold identifiers and not the elements themselves.
 */
@Serializable
data class SpdxDocument(
    /** The specification version, for example `SPDX-2.3`. */
    val spdxVersion: SpdxVersion,
    /** The license of the metadata itself. SPDX asks for `CC0-1.0`. */
    val dataLicense: String,
    /** The identifier of the document. This is always [SpdxRef.DOCUMENT]. */
    @SerialName("SPDXID") val spdxId: SpdxRef,
    /** The name of the document, for example the directory or the image that was scanned. */
    val name: String,
    /** The URI that makes the document unique. Two documents must not share it. */
    val documentNamespace: String,
    /** Who wrote the document, and when. */
    val creationInfo: SpdxCreationInfo,
    /** Free text about the document. */
    val comment: String? = null,
    /** The elements that the document is about, if the producer did not use a relationship. */
    val documentDescribes: List<SpdxRef> = emptyList(),
    /** The other SPDX documents that this document points to. */
    val externalDocumentRefs: List<SpdxExternalDocumentRef> = emptyList(),
    /** The licenses that this document defines itself, because the SPDX license list has no id. */
    val hasExtractedLicensingInfos: List<SpdxExtractedLicensingInfo> = emptyList(),
    /** Annotations about the document. */
    val annotations: List<SpdxAnnotation> = emptyList(),
    /** The packages that the producer found. */
    val packages: List<SpdxPackage> = emptyList(),
    /** The files that the producer found. */
    val files: List<SpdxFile> = emptyList(),
    /** The parts of files that the producer described. */
    val snippets: List<SpdxSnippet> = emptyList(),
    /** How the elements relate to each other. */
    val relationships: List<SpdxRelationship> = emptyList(),
) {
    /** The packages by their identifier. */
    val packagesById: Map<SpdxRef, SpdxPackage> by lazy { packages.associateBy { it.spdxId } }

    /** The files by their identifier. */
    val filesById: Map<SpdxRef, SpdxFile> by lazy { files.associateBy { it.spdxId } }

    /** The snippets by their identifier. */
    val snippetsById: Map<SpdxRef, SpdxSnippet> by lazy { snippets.associateBy { it.spdxId } }

    /**
     * The identifiers of the elements that the document is about.
     *
     * The list joins [documentDescribes] and the targets of the
     * [SpdxRelationshipType.DESCRIBES] relationships of the document.
     */
    val describedElements: List<SpdxRef> by lazy {
        (
            documentDescribes +
                relationships
                    .filter { it.spdxElementId == spdxId && it.relationshipType == SpdxRelationshipType.DESCRIBES }
                    .map { it.relatedSpdxElement }
        ).distinct()
    }

    /** Returns the package or the file for [ref], or `null` if the document has no such element. */
    fun element(ref: SpdxRef): SpdxElement? = packagesById[ref] ?: filesById[ref] ?: snippetsById[ref]
}

/**
 * An element of an SPDX document that a relationship can point to.
 *
 * The interface is sealed, thus a `when` on it covers every kind of element.
 */
sealed interface SpdxElement {
    /** The identifier of the element in its document. */
    val spdxId: SpdxRef

    /**
     * The name of the element: the package name, the file name, or the name of the snippet.
     *
     * A snippet is permitted to have no name, thus the value is nullable.
     */
    val name: String?
}

/** Who wrote the document, and when. */
@Serializable
data class SpdxCreationInfo(
    /** When the document was written. SPDX asks for UTC. */
    val created: Instant,
    /** The persons, the organizations and the tools that wrote the document. */
    val creators: List<SpdxActor>,
    /** Free text about how the document was written. */
    val comment: String? = null,
    /** The version of the SPDX license list that the license identifiers come from. */
    val licenseListVersion: String? = null,
) {
    /** The tools that wrote the document. */
    val tools: List<SpdxActor.Tool> get() = creators.filterIsInstance<SpdxActor.Tool>()
}

/**
 * A pointer to a different SPDX document.
 *
 * An identifier of the form `DocumentRef-<id>:SPDXRef-<id>` points into the document that
 * [externalDocumentId] names.
 */
@Serializable
data class SpdxExternalDocumentRef(
    /** The local name of the other document, for example `DocumentRef-spdx-tool-1.2`. */
    val externalDocumentId: String,
    /** The namespace URI of the other document. */
    val spdxDocument: String,
    /** The checksum of the other document. */
    val checksum: SpdxChecksum,
)

/**
 * A license that the document defines itself.
 *
 * The producer writes one of these when a license has no identifier in the SPDX license list. The
 * [licenseId] then starts with `LicenseRef-`.
 */
@Serializable
data class SpdxExtractedLicensingInfo(
    /** The identifier that the document uses for this license. */
    val licenseId: SpdxLicenseId,
    /** The license text as it was found. */
    val extractedText: String,
    /** The name of the license, if the producer knows one. */
    val name: String? = null,
    /** Pages that describe the license. */
    val seeAlsos: List<String> = emptyList(),
    /** Free text about the license. */
    val comment: String? = null,
)

/** A comment that a person, an organization or a tool wrote about an element. */
@Serializable
data class SpdxAnnotation(
    /** When the annotation was written. */
    val annotationDate: Instant,
    /** Why the annotation was written. */
    val annotationType: SpdxAnnotationType,
    /** Who wrote the annotation. */
    val annotator: SpdxActor,
    /** The text of the annotation. */
    val comment: String,
)

/**
 * How one element relates to a second element.
 *
 * Read the relationship as "[spdxElementId] [relationshipType] [relatedSpdxElement]", for example
 * "SPDXRef-Package-a DEPENDENCY_OF SPDXRef-Package-b".
 *
 * The related element is permitted to be [SpdxRef.NONE] or [SpdxRef.NO_ASSERTION], thus read
 * [SpdxRef.isSentinel] before you look the identifier up.
 */
@Serializable
data class SpdxRelationship(
    /** The element that the relationship starts at. */
    val spdxElementId: SpdxRef,
    /** The element that the relationship points to. */
    val relatedSpdxElement: SpdxRef,
    /** The kind of the relationship. */
    val relationshipType: SpdxRelationshipType,
    /** Free text about the relationship. Syft writes the evidence here. */
    val comment: String? = null,
)
