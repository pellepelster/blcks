package de.solidblocks.syft

import de.solidblocks.syft.cyclonedx.CycloneDxBom
import de.solidblocks.syft.spdx.SpdxDocument
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import java.io.InputStream

/**
 * Reads SPDX and CycloneDX documents in their JSON serialization.
 *
 * ```
 * val bom = SbomParser.parseCycloneDx(Path.of("sbom.json").inputStream())
 * bom.allComponents.mapNotNull { it.purl }
 * ```
 *
 * The parser accepts fields that it does not know, thus a document of a newer specification version
 * still parses and the fields that this module models are read. A value that breaks the
 * specification, such as an unknown relationship type, is an [SbomParseException].
 */
object SbomParser {
    /**
     * The JSON reader that the parser uses.
     *
     * It is public so that a caller can read a part of a document with the same settings, for
     * example one [de.solidblocks.syft.cyclonedx.CycloneDxComponent] out of a message.
     */
    val json: Json =
        Json {
            ignoreUnknownKeys = true
            explicitNulls = false
            encodeDefaults = false
        }

    /**
     * Names the format of [document], or returns `null` if it is neither SPDX nor CycloneDX.
     *
     * The method looks for the first field name that only one of the two formats has. It does not
     * parse the document, thus it is cheap on a large file.
     */
    fun detectFormat(document: String): SbomFormat? {
        val marker = FORMAT_MARKER.find(document) ?: return null
        return if (marker.groupValues[1] == "spdxVersion") SbomFormat.SPDX else SbomFormat.CYCLONE_DX
    }

    /**
     * Reads a document of either format.
     *
     * Throws [SbomParseException] if the format cannot be named, or if the document is not valid.
     */
    fun parse(document: String): Sbom =
        when (detectFormat(document)) {
            SbomFormat.SPDX -> Sbom.Spdx(parseSpdx(document))
            SbomFormat.CYCLONE_DX -> Sbom.CycloneDx(parseCycloneDx(document))
            null ->
                throw SbomParseException(
                    "the document is neither SPDX nor CycloneDX, it has no 'spdxVersion' and no 'bomFormat' field",
                )
        }

    /**
     * Reads a document of either format from [input], and closes [input].
     *
     * The whole stream is read into memory, because the format is only known after the field that
     * names it was read. Call [parseSpdx] or [parseCycloneDx] where the format is already known:
     * those read the stream as they parse it.
     */
    fun parse(input: InputStream): Sbom = parse(input.use { it.readBytes().decodeToString() })

    /** Reads an SPDX document. */
    fun parseSpdx(document: String): SpdxDocument = wrap("SPDX") { json.decodeFromString(document) }

    /** Reads an SPDX document from [input], and closes [input]. */
    @OptIn(ExperimentalSerializationApi::class)
    fun parseSpdx(input: InputStream): SpdxDocument = wrap("SPDX") { input.use { json.decodeFromStream(it) } }

    /** Reads a CycloneDX bill of materials. */
    fun parseCycloneDx(document: String): CycloneDxBom = wrap("CycloneDX") { json.decodeFromString(document) }

    /** Reads a CycloneDX bill of materials from [input], and closes [input]. */
    @OptIn(ExperimentalSerializationApi::class)
    fun parseCycloneDx(input: InputStream): CycloneDxBom = wrap("CycloneDX") { input.use { json.decodeFromStream(it) } }

    /** Writes [document] back to JSON. */
    fun write(document: SpdxDocument): String = json.encodeToString(SpdxDocument.serializer(), document)

    /** Writes [bom] back to JSON. */
    fun write(bom: CycloneDxBom): String = json.encodeToString(CycloneDxBom.serializer(), bom)

    /**
     * The field names that name the format.
     *
     * `spdxVersion` is only in SPDX, `bomFormat` and `specVersion` are only in CycloneDX. The first
     * one that the document holds decides, thus the field order of the producer does not matter.
     */
    private val FORMAT_MARKER = Regex("""["'](spdxVersion|bomFormat|specVersion)["']\s*:""")

    /**
     * Runs [block] and turns a failure into an [SbomParseException].
     *
     * `SerializationException` is an `IllegalArgumentException`, and so are the checks of the value
     * classes of this module, thus one catch covers both.
     */
    private inline fun <T> wrap(
        format: String,
        block: () -> T,
    ): T =
        try {
            block()
        } catch (e: IllegalArgumentException) {
            throw SbomParseException("not a valid $format document: ${e.message}", e)
        }
}
