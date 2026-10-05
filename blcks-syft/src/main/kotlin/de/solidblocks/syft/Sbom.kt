package de.solidblocks.syft

import de.solidblocks.syft.cyclonedx.CycloneDxBom
import de.solidblocks.syft.spdx.SpdxDocument
import java.time.Instant

enum class SbomFormat {
    SPDX,

    CYCLONE_DX,
}

sealed interface Sbom {
    val format: SbomFormat

    val timestamp: Instant?

    data class Spdx(
        val document: SpdxDocument,
    ) : Sbom {
        override val format get() = SbomFormat.SPDX

        override val timestamp get() = document.creationInfo.created
    }

    data class CycloneDx(
        val bom: CycloneDxBom,
    ) : Sbom {
        override val format get() = SbomFormat.CYCLONE_DX

        override val timestamp get() = bom.metadata?.timestamp?.toInstant()
    }
}

class SbomParseException(
    message: String,
    cause: Throwable? = null,
) : RuntimeException(message, cause)
