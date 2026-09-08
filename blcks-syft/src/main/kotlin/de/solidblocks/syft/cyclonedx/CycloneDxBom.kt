@file:UseSerializers(OffsetDateTimeSerializer::class)

package de.solidblocks.syft.cyclonedx

import de.solidblocks.syft.OffsetDateTimeSerializer
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.UseSerializers
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonContentPolymorphicSerializer
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.time.OffsetDateTime

/**
 * A CycloneDX bill of materials, the root of the CycloneDX JSON serialization.
 *
 * The BOM holds the components that the producer found and the dependencies between them. The thing
 * that the BOM is about is [CycloneDxMetadata.component], and it is not part of [components].
 *
 * The dependency entries hold identifiers and not the components themselves, thus use
 * [componentsByRef] to look a component up.
 */
@Serializable
data class CycloneDxBom(
    /** The specification version, for example `1.7`. */
    val specVersion: CycloneDxSpecVersion,
    /** The format name. CycloneDX asks for `CycloneDX`. */
    val bomFormat: String = "CycloneDX",
    /** The JSON schema of the BOM. */
    @SerialName("\$schema") val schema: String? = null,
    /** The serial number that names this BOM. */
    val serialNumber: CycloneDxSerialNumber? = null,
    /** How often this serial number was written. The first BOM has version 1. */
    val version: Int = 1,
    /** Who wrote the BOM, when, and what it is about. */
    val metadata: CycloneDxMetadata? = null,
    /** The components that the producer found. */
    val components: List<CycloneDxComponent> = emptyList(),
    /** The services that the thing in the BOM calls. */
    val services: List<CycloneDxService> = emptyList(),
    /** Pages and files about the BOM. */
    val externalReferences: List<CycloneDxExternalReference> = emptyList(),
    /** What every component needs. */
    val dependencies: List<CycloneDxDependency> = emptyList(),
    /** How complete the parts of the BOM are. */
    val compositions: List<CycloneDxComposition> = emptyList(),
    /** The vulnerabilities of the components. A scanner writes these. */
    val vulnerabilities: List<CycloneDxVulnerability> = emptyList(),
    /** Name and value pairs about the BOM. */
    val properties: List<CycloneDxProperty> = emptyList(),
) {
    /** [components] and every component that they hold, in depth first order. */
    val allComponents: List<CycloneDxComponent> by lazy { components.flatMap { it.flatten() } }

    /** [allComponents] by their identifier. A component without an identifier is not in the map. */
    val componentsByRef: Map<BomRef, CycloneDxComponent> by lazy {
        allComponents.mapNotNull { component -> component.bomRef?.let { it to component } }.toMap()
    }

    /** [services] and every service that they hold, by their identifier. */
    val servicesByRef: Map<BomRef, CycloneDxService> by lazy {
        services.flatMap { it.flatten() }.mapNotNull { service -> service.bomRef?.let { it to service } }.toMap()
    }

    /** The dependency entries by the identifier that they are about. */
    val dependenciesByRef: Map<BomRef, CycloneDxDependency> by lazy { dependencies.associateBy { it.ref } }

    /** Returns the components that [ref] needs. An identifier that no component holds is left out. */
    fun dependenciesOf(ref: BomRef): List<CycloneDxComponent> =
        dependenciesByRef[ref]?.dependsOn.orEmpty().mapNotNull { componentsByRef[it] }
}

/**
 * Who wrote the BOM, when, and what it is about.
 *
 * [component] is the thing that the BOM describes, for example the directory or the image that was
 * scanned. It is not one of [CycloneDxBom.components].
 */
@Serializable
data class CycloneDxMetadata(
    /** When the BOM was written, with the offset that the producer used. */
    val timestamp: OffsetDateTime? = null,
    /** Where in its life the thing was when the BOM was written. CycloneDX 1.5 and later. */
    val lifecycles: List<CycloneDxLifecycle> = emptyList(),
    /** The tools that wrote the BOM. */
    val tools: CycloneDxTools? = null,
    /** The persons that wrote the BOM. */
    val authors: List<CycloneDxContact> = emptyList(),
    /** The thing that the BOM is about. */
    val component: CycloneDxComponent? = null,
    /** Who makes the thing. CycloneDX 1.6 and later. */
    val manufacturer: CycloneDxOrganization? = null,
    /** Who makes the thing. Replaced by [manufacturer] in CycloneDX 1.6. */
    val manufacture: CycloneDxOrganization? = null,
    /** Who ships the thing. */
    val supplier: CycloneDxOrganization? = null,
    /** The licenses of the BOM itself. */
    val licenses: List<CycloneDxLicenseChoice> = emptyList(),
    /** Name and value pairs about the BOM. */
    val properties: List<CycloneDxProperty> = emptyList(),
)

/**
 * Where in its life the thing was when the BOM was written.
 *
 * CycloneDX gives a list of phases, and it also permits a phase that the producer names itself. The
 * sealed type keeps the two apart.
 */
@Serializable(with = CycloneDxLifecycleSerializer::class)
sealed interface CycloneDxLifecycle {
    /** A phase from the list of the specification, for example `build`. */
    @Serializable
    data class Phase(
        /** The name of the phase. */
        val phase: String,
    ) : CycloneDxLifecycle

    /** A phase that the producer names itself. */
    @Serializable
    data class Named(
        /** The name of the phase. */
        val name: String,
        /** What happens in the phase. */
        val description: String? = null,
    ) : CycloneDxLifecycle
}

internal object CycloneDxLifecycleSerializer :
    JsonContentPolymorphicSerializer<CycloneDxLifecycle>(CycloneDxLifecycle::class) {
    override fun selectDeserializer(element: JsonElement) =
        if (element.jsonObject.containsKey("phase")) {
            CycloneDxLifecycle.Phase.serializer()
        } else {
            CycloneDxLifecycle.Named.serializer()
        }
}

/**
 * The tools that wrote the BOM.
 *
 * CycloneDX changed the shape of this field in 1.5: it was a list of tools, and it is now an object
 * that holds components and services. A producer is permitted to write either shape, and Syft writes
 * the new one. The sealed type reads both.
 */
@Serializable(with = CycloneDxToolsSerializer::class)
sealed interface CycloneDxTools {
    /** The shape of CycloneDX 1.4 and earlier: a list of tools. */
    data class Legacy(
        /** The tools. */
        val tools: List<CycloneDxTool>,
    ) : CycloneDxTools

    /** The shape of CycloneDX 1.5 and later: components and services. */
    @Serializable
    data class Modern(
        /** The tools, as components. */
        val components: List<CycloneDxComponent> = emptyList(),
        /** The tools, as services. */
        val services: List<CycloneDxService> = emptyList(),
    ) : CycloneDxTools

    /** The names of the tools, whichever shape the BOM used. */
    val names: List<String>
        get() =
            when (this) {
                is Legacy -> tools.mapNotNull { it.name }
                is Modern -> components.map { it.name } + services.map { it.name }
            }
}

/** A tool in the shape of CycloneDX 1.4 and earlier. */
@Serializable
data class CycloneDxTool(
    /** Who makes the tool. */
    val vendor: String? = null,
    /** The name of the tool, for example `syft`. */
    val name: String? = null,
    /** The version of the tool. */
    val version: String? = null,
    /** The hashes of the tool. */
    val hashes: List<CycloneDxHash> = emptyList(),
    /** Pages and files about the tool. */
    val externalReferences: List<CycloneDxExternalReference> = emptyList(),
)

/**
 * Reads `metadata.tools` in both shapes.
 *
 * A JSON array is the shape of CycloneDX 1.4 and earlier, a JSON object is the shape of 1.5 and
 * later. The two shapes are not both objects, thus this serializer looks at the JSON element itself
 * instead of at one of its fields.
 */
internal object CycloneDxToolsSerializer : KSerializer<CycloneDxTools> {
    private val legacy = ListSerializer(CycloneDxTool.serializer())

    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("CycloneDxTools")

    override fun deserialize(decoder: Decoder): CycloneDxTools {
        val input = decoder as? JsonDecoder ?: throw SerializationException("metadata.tools needs a JSON decoder")
        return when (val element = input.decodeJsonElement()) {
            is JsonArray -> CycloneDxTools.Legacy(input.json.decodeFromJsonElement(legacy, element))
            is JsonObject ->
                input.json.decodeFromJsonElement(CycloneDxTools.Modern.serializer(), element)
            else -> throw SerializationException("metadata.tools must be a JSON array or a JSON object")
        }
    }

    override fun serialize(
        encoder: Encoder,
        value: CycloneDxTools,
    ) {
        val output = encoder as? JsonEncoder ?: throw SerializationException("metadata.tools needs a JSON encoder")
        when (value) {
            is CycloneDxTools.Legacy -> output.encodeJsonElement(output.json.encodeToJsonElement(legacy, value.tools))
            is CycloneDxTools.Modern ->
                output.encodeJsonElement(
                    output.json.encodeToJsonElement(CycloneDxTools.Modern.serializer(), value),
                )
        }
    }
}
