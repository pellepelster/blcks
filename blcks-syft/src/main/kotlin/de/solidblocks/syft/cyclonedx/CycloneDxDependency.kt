package de.solidblocks.syft.cyclonedx

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class CycloneDxDependency(
    val ref: BomRef,
    val dependsOn: List<BomRef> = emptyList(),
    val provides: List<BomRef> = emptyList(),
)

@Serializable
data class CycloneDxComposition(
    val aggregate: CycloneDxAggregate,
    @SerialName("bom-ref") val bomRef: BomRef? = null,
    val assemblies: List<BomRef> = emptyList(),
    val dependencies: List<BomRef> = emptyList(),
    val vulnerabilities: List<BomRef> = emptyList(),
)

@Serializable
data class CycloneDxService(
    val name: String,
    @SerialName("bom-ref") val bomRef: BomRef? = null,
    val provider: CycloneDxOrganization? = null,
    val group: String? = null,
    val version: String? = null,
    val description: String? = null,
    val endpoints: List<String> = emptyList(),
    val authenticated: Boolean? = null,
    @SerialName("x-trust-boundary") val crossesTrustBoundary: Boolean? = null,
    val trustZone: String? = null,
    val licenses: List<CycloneDxLicenseChoice> = emptyList(),
    val externalReferences: List<CycloneDxExternalReference> = emptyList(),
    val services: List<CycloneDxService> = emptyList(),
    val properties: List<CycloneDxProperty> = emptyList(),
) {
    fun flatten(): List<CycloneDxService> = listOf(this) + services.flatMap { it.flatten() }
}
