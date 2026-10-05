package de.solidblocks.syft.spdx

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonContentPolymorphicSerializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonObject

@Serializable
data class SpdxSnippet(
    @SerialName("SPDXID") override val spdxId: SpdxRef,
    val snippetFromFile: SpdxRef,
    val ranges: List<SpdxRange>,
    override val name: String? = null,
    val licenseConcluded: SpdxLicenseExpression? = null,
    val licenseInfoInSnippets: List<SpdxLicenseExpression> = emptyList(),
    val licenseComments: String? = null,
    val copyrightText: SpdxCopyrightText? = null,
    val comment: String? = null,
    val attributionTexts: List<String> = emptyList(),
    val annotations: List<SpdxAnnotation> = emptyList(),
) : SpdxElement

@Serializable
data class SpdxRange(
    val startPointer: SpdxPointer,
    val endPointer: SpdxPointer,
) {
    val isByteRange: Boolean get() = startPointer is SpdxPointer.ByteOffset
}

@Serializable(with = SpdxPointerSerializer::class)
sealed interface SpdxPointer {
    val reference: SpdxRef

    @Serializable
    data class ByteOffset(
        override val reference: SpdxRef,
        val offset: Int,
    ) : SpdxPointer

    @Serializable
    data class LineNumber(
        override val reference: SpdxRef,
        val lineNumber: Int,
    ) : SpdxPointer
}

internal object SpdxPointerSerializer : JsonContentPolymorphicSerializer<SpdxPointer>(SpdxPointer::class) {
    override fun selectDeserializer(element: JsonElement) =
        if (element.jsonObject.containsKey("offset")) {
            SpdxPointer.ByteOffset.serializer()
        } else {
            SpdxPointer.LineNumber.serializer()
        }
}
