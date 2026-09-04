package de.solidblocks.syft.cyclonedx

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A name and value pair that a producer puts on a BOM, a component or a service.
 *
 * The names are not in the specification. A producer uses its own prefix, for example
 * `syft:package:foundBy`.
 */
@Serializable
data class CycloneDxProperty(
    /** The name of the property. */
    val name: String,
    /** The value of the property. A property without a value states only that the name is true. */
    val value: String? = null,
)

/** Returns the value of the first property with [name], or `null` if the list has none. */
fun List<CycloneDxProperty>.property(name: String) = firstOrNull { it.name == name }?.value

/** Returns the values of every property with [name], in the order of the list. */
fun List<CycloneDxProperty>.properties(name: String) = filter { it.name == name }.mapNotNull { it.value }

/** A company or a group that supplies, makes or ships a component. */
@Serializable
data class CycloneDxOrganization(
    /** The identifier of the organization in this BOM. */
    @SerialName("bom-ref") val bomRef: BomRef? = null,
    /** The name of the organization. */
    val name: String? = null,
    /** The postal address of the organization. */
    val address: String? = null,
    /** The pages of the organization. */
    val url: List<String> = emptyList(),
    /** The persons to write to. */
    val contact: List<CycloneDxContact> = emptyList(),
)

/** A person to write to. */
@Serializable
data class CycloneDxContact(
    /** The identifier of the person in this BOM. */
    @SerialName("bom-ref") val bomRef: BomRef? = null,
    /** The name of the person. */
    val name: String? = null,
    /** The email address of the person. */
    val email: String? = null,
    /** The telephone number of the person. */
    val phone: String? = null,
)

/**
 * A hash of the file of a component.
 *
 * Syft writes a SHA-1 and a SHA-256 hash for every file that it read.
 */
@Serializable
data class CycloneDxHash(
    /** The algorithm that made [content]. */
    val alg: CycloneDxHashAlgorithm,
    /** The hash as lower case hexadecimal. */
    val content: String,
)

/** Returns the hash for [algorithm], or `null` if the list does not hold one. */
fun List<CycloneDxHash>.hash(algorithm: CycloneDxHashAlgorithm) = firstOrNull { it.alg == algorithm }

/**
 * Text or binary data that is written into the BOM itself, for example a license text.
 *
 * [encoding] is `base64` when [content] is binary, and is missing when [content] is plain text.
 */
@Serializable
data class CycloneDxAttachment(
    /** The data. */
    val content: String,
    /** The media type of the data, for example `text/plain`. */
    val contentType: String? = null,
    /** `base64`, or missing for plain text. */
    val encoding: String? = null,
)
