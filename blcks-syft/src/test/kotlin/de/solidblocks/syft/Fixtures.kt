package de.solidblocks.syft

import de.solidblocks.syft.cyclonedx.CycloneDxBom
import de.solidblocks.syft.spdx.SpdxDocument
import java.io.InputStream
import java.util.zip.GZIPInputStream

/**
 * The documents that Syft 1.51.1 wrote, in both formats.
 *
 * [SPDX] and [CYCLONE_DX] are one scan of a workstation, and they are large: 2207 packages and 5140
 * files. The `DEBIAN13_` documents are three scans of one Debian 13.6 container:
 *
 * 1. `BEFORE` is the container as the image gives it.
 * 2. `UPGRADED` is the same container after `apt-get update && apt-get dist-upgrade`. Two packages
 *    have a new version.
 * 3. `CHANGED` is the upgraded container after `apt-get install jq` and `apt-get purge tzdata`.
 *    Three packages are added and one is removed.
 *
 * Every scan is `syft scan dir:/var/lib/dpkg`, and every scan wrote both formats, thus a document of
 * the one format can be compared with the document of the other.
 *
 * The files are kept as gzip, because they are 13 MB as plain JSON. The two large documents are
 * parsed once and cached, because every test reads the same two.
 */
internal object Fixtures {
    /** The SPDX 2.3 document of the workstation scan. */
    const val SPDX = "syft-spdx-2.3.json.gz"

    /** The CycloneDX 1.7 BOM of the workstation scan. */
    const val CYCLONE_DX = "syft-cyclonedx-1.7.json.gz"

    /** Debian 13.6 as the image gives it. */
    const val DEBIAN13_BEFORE_SPDX = "debian13-before-spdx.json.gz"
    const val DEBIAN13_BEFORE_CYCLONE_DX = "debian13-before-cyclonedx.json.gz"

    /** The same container after `apt-get dist-upgrade`. */
    const val DEBIAN13_UPGRADED_SPDX = "debian13-upgraded-spdx.json.gz"
    const val DEBIAN13_UPGRADED_CYCLONE_DX = "debian13-upgraded-cyclonedx.json.gz"

    /** The upgraded container after `apt-get install jq` and `apt-get purge tzdata`. */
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
