@file:UseSerializers(InstantSerializer::class)

package de.solidblocks.syft.spdx

import de.solidblocks.syft.InstantSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import java.time.Instant

@Serializable
data class SpdxDocument(
    val spdxVersion: SpdxVersion,
    val dataLicense: String,
    @SerialName("SPDXID") val spdxId: SpdxRef,
    val name: String,
    val documentNamespace: String,
    val creationInfo: SpdxCreationInfo,
    val comment: String? = null,
    val documentDescribes: List<SpdxRef> = emptyList(),
    val externalDocumentRefs: List<SpdxExternalDocumentRef> = emptyList(),
    val hasExtractedLicensingInfos: List<SpdxExtractedLicensingInfo> = emptyList(),
    val annotations: List<SpdxAnnotation> = emptyList(),
    val packages: List<SpdxPackage> = emptyList(),
    val files: List<SpdxFile> = emptyList(),
    val snippets: List<SpdxSnippet> = emptyList(),
    val relationships: List<SpdxRelationship> = emptyList(),
) {
    val packagesById: Map<SpdxRef, SpdxPackage> by lazy { packages.associateBy { it.spdxId } }

    val filesById: Map<SpdxRef, SpdxFile> by lazy { files.associateBy { it.spdxId } }

    val snippetsById: Map<SpdxRef, SpdxSnippet> by lazy { snippets.associateBy { it.spdxId } }

    val describedElements: List<SpdxRef> by lazy {
        (
            documentDescribes +
                relationships
                    .filter { it.spdxElementId == spdxId && it.relationshipType == SpdxRelationshipType.DESCRIBES }
                    .map { it.relatedSpdxElement }
        ).distinct()
    }

    fun element(ref: SpdxRef): SpdxElement? = packagesById[ref] ?: filesById[ref] ?: snippetsById[ref]
}

sealed interface SpdxElement {
    val spdxId: SpdxRef

    val name: String?
}

@Serializable
data class SpdxCreationInfo(
    val created: Instant,
    val creators: List<SpdxActor>,
    val comment: String? = null,
    val licenseListVersion: String? = null,
) {
    val tools: List<SpdxActor.Tool> get() = creators.filterIsInstance<SpdxActor.Tool>()
}

@Serializable
data class SpdxExternalDocumentRef(
    val externalDocumentId: String,
    val spdxDocument: String,
    val checksum: SpdxChecksum,
)

@Serializable
data class SpdxExtractedLicensingInfo(
    val licenseId: SpdxLicenseId,
    val extractedText: String,
    val name: String? = null,
    val seeAlsos: List<String> = emptyList(),
    val comment: String? = null,
)

@Serializable
data class SpdxAnnotation(
    val annotationDate: Instant,
    val annotationType: SpdxAnnotationType,
    val annotator: SpdxActor,
    val comment: String,
)

@Serializable
data class SpdxRelationship(
    val spdxElementId: SpdxRef,
    val relatedSpdxElement: SpdxRef,
    val relationshipType: SpdxRelationshipType,
    val comment: String? = null,
)
