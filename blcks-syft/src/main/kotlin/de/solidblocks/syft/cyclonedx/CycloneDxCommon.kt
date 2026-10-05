package de.solidblocks.syft.cyclonedx

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class CycloneDxProperty(
    val name: String,
    val value: String? = null,
)

fun List<CycloneDxProperty>.property(name: String) = firstOrNull { it.name == name }?.value

fun List<CycloneDxProperty>.properties(name: String) = filter { it.name == name }.mapNotNull { it.value }

@Serializable
data class CycloneDxOrganization(
    @SerialName("bom-ref") val bomRef: BomRef? = null,
    val name: String? = null,
    val address: String? = null,
    val url: List<String> = emptyList(),
    val contact: List<CycloneDxContact> = emptyList(),
)

@Serializable
data class CycloneDxContact(
    @SerialName("bom-ref") val bomRef: BomRef? = null,
    val name: String? = null,
    val email: String? = null,
    val phone: String? = null,
)

@Serializable
data class CycloneDxHash(
    val alg: CycloneDxHashAlgorithm,
    val content: String,
)

fun List<CycloneDxHash>.hash(algorithm: CycloneDxHashAlgorithm) = firstOrNull { it.alg == algorithm }

@Serializable
data class CycloneDxAttachment(
    val content: String,
    val contentType: String? = null,
    val encoding: String? = null,
)
