package de.solidblocks.syft.cyclonedx

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * What one component or service needs.
 *
 * The entry says that [ref] needs every component in [dependsOn]. A component with no entry has an
 * unknown dependency list, and a component with an empty [dependsOn] needs nothing. The two are not
 * the same thing.
 *
 * The identifiers point to [CycloneDxComponent.bomRef] or [CycloneDxService.bomRef]. Use
 * [CycloneDxBom.componentsByRef] to look them up.
 */
@Serializable
data class CycloneDxDependency(
    /** The component or the service that needs the others. */
    val ref: BomRef,
    /** What it needs. */
    val dependsOn: List<BomRef> = emptyList(),
    /** What it gives to the others, for a service that implements an interface. CycloneDX 1.6 and later. */
    val provides: List<BomRef> = emptyList(),
)

/**
 * How complete one part of the BOM is.
 *
 * A producer that read only the direct dependencies of a component writes a composition with
 * [CycloneDxAggregate.INCOMPLETE_FIRST_PARTY_ONLY], thus a reader knows that the list is not the
 * whole tree.
 */
@Serializable
data class CycloneDxComposition(
    /** How complete the named parts are. */
    val aggregate: CycloneDxAggregate,
    /** The identifier of the composition in this BOM. */
    @SerialName("bom-ref") val bomRef: BomRef? = null,
    /** The components and the services that the statement is about. */
    val assemblies: List<BomRef> = emptyList(),
    /** The dependency entries that the statement is about. */
    val dependencies: List<BomRef> = emptyList(),
    /** The vulnerabilities that the statement is about. */
    val vulnerabilities: List<BomRef> = emptyList(),
)

/**
 * A service that the thing in the BOM calls.
 *
 * Syft does not write services, but a producer that reads a deployment does.
 */
@Serializable
data class CycloneDxService(
    /** The name of the service. */
    val name: String,
    /** The identifier of the service in this BOM. */
    @SerialName("bom-ref") val bomRef: BomRef? = null,
    /** Who runs the service. */
    val provider: CycloneDxOrganization? = null,
    /** The group of the service. */
    val group: String? = null,
    /** The version of the service. */
    val version: String? = null,
    /** A description of the service. */
    val description: String? = null,
    /** The URIs that the service answers on. */
    val endpoints: List<String> = emptyList(),
    /** True if the caller must sign in. */
    val authenticated: Boolean? = null,
    /** True if the call leaves the trust boundary. */
    @SerialName("x-trust-boundary") val crossesTrustBoundary: Boolean? = null,
    /** The trust zone that the service is in. CycloneDX 1.6 and later. */
    val trustZone: String? = null,
    /** The licenses of the service. */
    val licenses: List<CycloneDxLicenseChoice> = emptyList(),
    /** Pages and files about the service. */
    val externalReferences: List<CycloneDxExternalReference> = emptyList(),
    /** The services that this service holds. */
    val services: List<CycloneDxService> = emptyList(),
    /** Name and value pairs about the service. */
    val properties: List<CycloneDxProperty> = emptyList(),
) {
    /** This service and every service below it, in depth first order. */
    fun flatten(): List<CycloneDxService> = listOf(this) + services.flatMap { it.flatten() }
}
