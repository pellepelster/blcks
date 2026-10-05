package de.solidblocks.syft

import de.solidblocks.syft.cyclonedx.CycloneDxBom
import de.solidblocks.syft.spdx.SpdxDocument
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import java.io.InputStream

object SbomParser {
    val json: Json =
        Json {
            ignoreUnknownKeys = true
            explicitNulls = false
            encodeDefaults = false
        }

    fun detectFormat(document: String): SbomFormat? {
        val marker = FORMAT_MARKER.find(document) ?: return null
        return if (marker.groupValues[1] == "spdxVersion") SbomFormat.SPDX else SbomFormat.CYCLONE_DX
    }

    fun parse(document: String): Sbom =
        when (detectFormat(document)) {
            SbomFormat.SPDX -> Sbom.Spdx(parseSpdx(document))
            SbomFormat.CYCLONE_DX -> Sbom.CycloneDx(parseCycloneDx(document))
            null ->
                throw SbomParseException(
                    "the document is neither SPDX nor CycloneDX, it has no 'spdxVersion' and no 'bomFormat' field",
                )
        }

    fun parse(input: InputStream): Sbom = parse(input.use { it.readBytes().decodeToString() })

    fun parseSpdx(document: String): SpdxDocument = wrap("SPDX") { json.decodeFromString(document) }

    @OptIn(ExperimentalSerializationApi::class)
    fun parseSpdx(input: InputStream): SpdxDocument = wrap("SPDX") { input.use { json.decodeFromStream(it) } }

    fun parseCycloneDx(document: String): CycloneDxBom = wrap("CycloneDX") { json.decodeFromString(document) }

    @OptIn(ExperimentalSerializationApi::class)
    fun parseCycloneDx(input: InputStream): CycloneDxBom = wrap("CycloneDX") { input.use { json.decodeFromStream(it) } }

    fun write(document: SpdxDocument): String = json.encodeToString(SpdxDocument.serializer(), document)

    fun write(bom: CycloneDxBom): String = json.encodeToString(CycloneDxBom.serializer(), bom)

    private val FORMAT_MARKER = Regex("""["'](spdxVersion|bomFormat|specVersion)["']\s*:""")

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
