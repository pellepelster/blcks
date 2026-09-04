package de.solidblocks.syft

import de.solidblocks.syft.cyclonedx.CycloneDxBom
import de.solidblocks.syft.spdx.SpdxDocument

/**
 * The SBOM document formats that this module reads.
 *
 * Syft writes both formats for the same scan, thus a caller can get either one.
 */
enum class SbomFormat {
    /** ISO/IEC 5962 SPDX, JSON serialization, version 2.2 or 2.3. */
    SPDX,

    /** OWASP CycloneDX, JSON serialization, version 1.2 to 1.7. */
    CYCLONE_DX,
}

/**
 * A parsed SBOM document of an unknown format.
 *
 * [SbomParser.parse] gives this type when the caller does not know which format the document has.
 * The type is sealed, thus a `when` on it covers both formats:
 *
 * ```
 * when (val sbom = SbomParser.parse(text)) {
 *     is Sbom.Spdx -> sbom.document.packages
 *     is Sbom.CycloneDx -> sbom.bom.components
 * }
 * ```
 *
 * Call [SbomParser.parseSpdx] or [SbomParser.parseCycloneDx] where the format is already known.
 */
sealed interface Sbom {
    /** The format of the document. */
    val format: SbomFormat

    /** An SPDX document. */
    data class Spdx(
        val document: SpdxDocument,
    ) : Sbom {
        override val format get() = SbomFormat.SPDX
    }

    /** A CycloneDX bill of materials. */
    data class CycloneDx(
        val bom: CycloneDxBom,
    ) : Sbom {
        override val format get() = SbomFormat.CYCLONE_DX
    }
}

/**
 * The document is not a valid SBOM of its format.
 *
 * The message names the JSON path and the value that caused the failure, because the underlying
 * serialization errors carry that path.
 */
class SbomParseException(
    message: String,
    cause: Throwable? = null,
) : RuntimeException(message, cause)
