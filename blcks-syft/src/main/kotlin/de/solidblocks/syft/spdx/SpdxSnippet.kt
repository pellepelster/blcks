package de.solidblocks.syft.spdx

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonContentPolymorphicSerializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonObject

/**
 * A part of a file that has a different origin or a different license than the file.
 *
 * Syft does not write snippets, but other producers do, thus the module reads them.
 */
@Serializable
data class SpdxSnippet(
    /** The identifier of the snippet in its document. */
    @SerialName("SPDXID") override val spdxId: SpdxRef,
    /** The file that the snippet is part of. */
    val snippetFromFile: SpdxRef,
    /** Where the snippet is in the file. */
    val ranges: List<SpdxRange>,
    /** The name of the snippet. */
    override val name: String? = null,
    /** The license that the producer concluded. */
    val licenseConcluded: SpdxLicenseExpression? = null,
    /** The licenses that the snippet itself names. */
    val licenseInfoInSnippets: List<SpdxLicenseExpression> = emptyList(),
    /** Free text about the license fields. */
    val licenseComments: String? = null,
    /** The copyright statement of the snippet. */
    val copyrightText: SpdxCopyrightText? = null,
    /** Free text about the snippet. */
    val comment: String? = null,
    /** Text that a license asks to keep with the snippet. */
    val attributionTexts: List<String> = emptyList(),
    /** Annotations about the snippet. */
    val annotations: List<SpdxAnnotation> = emptyList(),
) : SpdxElement

/**
 * Where a snippet starts and ends.
 *
 * The two pointers are of the same kind: either both count bytes, or both count lines.
 */
@Serializable
data class SpdxRange(
    /** The first byte or the first line of the snippet. */
    val startPointer: SpdxPointer,
    /** The last byte or the last line of the snippet. */
    val endPointer: SpdxPointer,
) {
    /** True if the range counts bytes, false if it counts lines. */
    val isByteRange: Boolean get() = startPointer is SpdxPointer.ByteOffset
}

/**
 * A place in a file.
 *
 * SPDX writes either a byte offset or a line number, and the two are different JSON shapes. The
 * sealed type keeps them apart, thus a caller does not read a line number as a byte offset.
 */
@Serializable(with = SpdxPointerSerializer::class)
sealed interface SpdxPointer {
    /** The file that the pointer is in. */
    val reference: SpdxRef

    /** A place given as a byte offset from the start of the file. */
    @Serializable
    data class ByteOffset(
        override val reference: SpdxRef,
        /** The number of bytes from the start of the file. */
        val offset: Int,
    ) : SpdxPointer

    /** A place given as a line number. */
    @Serializable
    data class LineNumber(
        override val reference: SpdxRef,
        /** The line, counted from the start of the file. */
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
