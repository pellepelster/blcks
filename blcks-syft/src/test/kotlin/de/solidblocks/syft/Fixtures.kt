package de.solidblocks.syft

import de.solidblocks.syft.cyclonedx.CycloneDxBom
import de.solidblocks.syft.spdx.SpdxDocument
import java.io.InputStream
import java.util.zip.GZIPInputStream

internal object Fixtures {
    const val SPDX = "syft-spdx-2.3.json.gz"

    const val CYCLONE_DX = "syft-cyclonedx-1.7.json.gz"

    const val DEBIAN13_BEFORE_SPDX = "debian13-before-spdx.json.gz"
    const val DEBIAN13_BEFORE_CYCLONE_DX = "debian13-before-cyclonedx.json.gz"

    const val DEBIAN13_UPGRADED_SPDX = "debian13-upgraded-spdx.json.gz"
    const val DEBIAN13_UPGRADED_CYCLONE_DX = "debian13-upgraded-cyclonedx.json.gz"

    const val DEBIAN13_CHANGED_SPDX = "debian13-changed-spdx.json.gz"
    const val DEBIAN13_CHANGED_CYCLONE_DX = "debian13-changed-cyclonedx.json.gz"

    val spdx: SpdxDocument by lazy { spdxOf(SPDX) }

    val cycloneDx: CycloneDxBom by lazy { cycloneDxOf(CYCLONE_DX) }

    fun spdxOf(name: String): SpdxDocument = SbomParser.parseSpdx(stream(name))

    fun cycloneDxOf(name: String): CycloneDxBom = SbomParser.parseCycloneDx(stream(name))

    fun stream(name: String): InputStream =
        GZIPInputStream(
            requireNotNull(Fixtures::class.java.getResourceAsStream("/syft/$name")) { "no test resource /syft/$name" },
        )

    fun text(name: String): String = stream(name).use { it.readBytes().decodeToString() }
}
