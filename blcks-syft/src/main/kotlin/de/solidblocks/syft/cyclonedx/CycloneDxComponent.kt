package de.solidblocks.syft.cyclonedx

import de.solidblocks.syft.Cpe
import de.solidblocks.syft.Purl
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A component of the thing that the BOM is about.
 *
 * Syft writes one component with the type [CycloneDxComponentType.LIBRARY] for every package that a
 * cataloger found, and one with the type [CycloneDxComponentType.FILE] for every file that it
 * hashed. It puts what it knows about a package into [properties], with the prefix `syft:`.
 *
 * A component can hold [components] of its own. Use [flatten] to walk the whole tree.
 */
@Serializable
data class CycloneDxComponent(
    /** What kind of thing the component is. */
    val type: CycloneDxComponentType,
    /** The name of the component, for example `accountsservice`. */
    val name: String,
    /**
     * The identifier of the component in this BOM.
     *
     * A [CycloneDxDependency] points to this value. The field is optional in the specification, but
     * a component without it cannot be the target of a dependency.
     */
    @SerialName("bom-ref") val bomRef: BomRef? = null,
    /** The version of the component, for example `23.13.9-2ubuntu6.1`. */
    val version: String? = null,
    /** The group of the component, for example the Maven group id. */
    val group: String? = null,
    /** The media type of the component, for the type [CycloneDxComponentType.FILE]. */
    @SerialName("mime-type") val mimeType: String? = null,
    /** Who ships the component. */
    val supplier: CycloneDxOrganization? = null,
    /** Who makes the component. CycloneDX 1.6 and later. */
    val manufacturer: CycloneDxOrganization? = null,
    /** Who wrote the component. CycloneDX 1.6 and later. */
    val authors: List<CycloneDxContact> = emptyList(),
    /** Who wrote the component. Replaced by [authors] in CycloneDX 1.6. */
    val author: String? = null,
    /** Who publishes the component. Syft writes the package maintainer here. */
    val publisher: String? = null,
    /** A description of the component. */
    val description: String? = null,
    /** How the component is used. */
    val scope: CycloneDxComponentScope? = null,
    /** The hashes of the file of the component. */
    val hashes: List<CycloneDxHash> = emptyList(),
    /** The licenses of the component. */
    val licenses: List<CycloneDxLicenseChoice> = emptyList(),
    /** The copyright statement of the component. */
    val copyright: String? = null,
    /** The CPE name of the component, for a vulnerability scanner. */
    val cpe: Cpe? = null,
    /** The package URL of the component, for a vulnerability scanner. */
    val purl: Purl? = null,
    /** A SWID tag of the component. */
    val swid: CycloneDxSwid? = null,
    /** True if the component was changed from its published form. Left over from CycloneDX 1.2. */
    val modified: Boolean? = null,
    /** Pages and files about the component. */
    val externalReferences: List<CycloneDxExternalReference> = emptyList(),
    /** The components that this component holds. */
    val components: List<CycloneDxComponent> = emptyList(),
    /** Name and value pairs about the component. */
    val properties: List<CycloneDxProperty> = emptyList(),
    /** Free words about the component. CycloneDX 1.6 and later. */
    val tags: List<String> = emptyList(),
) {
    /** This component and every component below it, in depth first order. */
    fun flatten(): List<CycloneDxComponent> = listOf(this) + components.flatMap { it.flatten() }

    /** The licenses that are a single license. An expression is not in this list. */
    val singleLicenses: List<CycloneDxLicense>
        get() = licenses.filterIsInstance<CycloneDxLicenseChoice.Single>().map { it.license }
}

/**
 * A SWID tag as in ISO/IEC 19770-2.
 *
 * A SWID tag names an installed piece of software. [text] holds the tag itself where the producer
 * wrote it into the BOM.
 */
@Serializable
data class CycloneDxSwid(
    /** The tag identifier. */
    val tagId: String,
    /** The name of the software. */
    val name: String,
    /** The version of the software. */
    val version: String? = null,
    /** How often the tag was written, counted from 0. */
    val tagVersion: Int? = null,
    /** True if the tag was made while the software was installed. */
    val patch: Boolean? = null,
    /** The tag itself. */
    val text: CycloneDxAttachment? = null,
    /** The page that holds the tag. */
    val url: String? = null,
)

/**
 * A page or a file about a component, a service or the BOM.
 *
 * [type] says what the reference points to, for example the version control system or the security
 * advisories.
 */
@Serializable
data class CycloneDxExternalReference(
    /** Where the reference points to. */
    val url: String,
    /** What the reference points to. */
    val type: CycloneDxExternalReferenceType,
    /** Free text about the reference. */
    val comment: String? = null,
    /** The hashes of the file that the reference points to. */
    val hashes: List<CycloneDxHash> = emptyList(),
)
