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

@Serializable
data class CycloneDxBom(
    val specVersion: CycloneDxSpecVersion,
    val bomFormat: String = "CycloneDX",
    @SerialName("\$schema") val schema: String? = null,
    val serialNumber: CycloneDxSerialNumber? = null,
    val version: Int = 1,
    val metadata: CycloneDxMetadata? = null,
    val components: List<CycloneDxComponent> = emptyList(),
    val services: List<CycloneDxService> = emptyList(),
    val externalReferences: List<CycloneDxExternalReference> = emptyList(),
    val dependencies: List<CycloneDxDependency> = emptyList(),
    val compositions: List<CycloneDxComposition> = emptyList(),
    val vulnerabilities: List<CycloneDxVulnerability> = emptyList(),
    val properties: List<CycloneDxProperty> = emptyList(),
) {
    val allComponents: List<CycloneDxComponent> by lazy { components.flatMap { it.flatten() } }

    val componentsByRef: Map<BomRef, CycloneDxComponent> by lazy {
        allComponents.mapNotNull { component -> component.bomRef?.let { it to component } }.toMap()
    }

    val servicesByRef: Map<BomRef, CycloneDxService> by lazy {
        services.flatMap { it.flatten() }.mapNotNull { service -> service.bomRef?.let { it to service } }.toMap()
    }

    val dependenciesByRef: Map<BomRef, CycloneDxDependency> by lazy { dependencies.associateBy { it.ref } }

    fun dependenciesOf(ref: BomRef): List<CycloneDxComponent> =
        dependenciesByRef[ref]?.dependsOn.orEmpty().mapNotNull { componentsByRef[it] }
}

@Serializable
data class CycloneDxMetadata(
    val timestamp: OffsetDateTime? = null,
    val lifecycles: List<CycloneDxLifecycle> = emptyList(),
    val tools: CycloneDxTools? = null,
    val authors: List<CycloneDxContact> = emptyList(),
    val component: CycloneDxComponent? = null,
    val manufacturer: CycloneDxOrganization? = null,
    val manufacture: CycloneDxOrganization? = null,
    val supplier: CycloneDxOrganization? = null,
    val licenses: List<CycloneDxLicenseChoice> = emptyList(),
    val properties: List<CycloneDxProperty> = emptyList(),
)

@Serializable(with = CycloneDxLifecycleSerializer::class)
sealed interface CycloneDxLifecycle {
    @Serializable
    data class Phase(
        val phase: String,
    ) : CycloneDxLifecycle

    @Serializable
    data class Named(
        val name: String,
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

@Serializable(with = CycloneDxToolsSerializer::class)
sealed interface CycloneDxTools {
    data class Legacy(
        val tools: List<CycloneDxTool>,
    ) : CycloneDxTools

    @Serializable
    data class Modern(
        val components: List<CycloneDxComponent> = emptyList(),
        val services: List<CycloneDxService> = emptyList(),
    ) : CycloneDxTools

    val names: List<String>
        get() =
            when (this) {
                is Legacy -> tools.mapNotNull { it.name }
                is Modern -> components.map { it.name } + services.map { it.name }
            }
}

@Serializable
data class CycloneDxTool(
    val vendor: String? = null,
    val name: String? = null,
    val version: String? = null,
    val hashes: List<CycloneDxHash> = emptyList(),
    val externalReferences: List<CycloneDxExternalReference> = emptyList(),
)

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
