package de.solidblocks.syft

import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Instant

/** When a document says the scan was made, whichever format it has. */
class SbomTimestampTest {
    @Test
    fun `an spdx document is timed by the moment it was created`() {
        val sbom = Sbom.Spdx(Fixtures.spdxOf(Fixtures.DEBIAN13_BEFORE_SPDX))

        sbom.timestamp shouldBe sbom.document.creationInfo.created
        sbom.timestamp.shouldNotBeNull()
    }

    @Test
    fun `a cyclonedx bom is timed by the timestamp of its metadata`() {
        val sbom = Sbom.CycloneDx(Fixtures.cycloneDxOf(Fixtures.DEBIAN13_BEFORE_CYCLONE_DX))

        sbom.timestamp shouldBe
            sbom.bom.metadata
                ?.timestamp
                ?.toInstant()
        sbom.timestamp.shouldNotBeNull()
    }

    /** Both formats of one scan say the same moment, give or take the pass that wrote each. */
    @Test
    fun `the two formats of one scan are timed within a minute of each other`() {
        val spdx = Sbom.Spdx(Fixtures.spdxOf(Fixtures.DEBIAN13_BEFORE_SPDX)).timestamp.shouldNotBeNull()
        val cycloneDx =
            Sbom.CycloneDx(Fixtures.cycloneDxOf(Fixtures.DEBIAN13_BEFORE_CYCLONE_DX)).timestamp.shouldNotBeNull()

        val apart = kotlin.math.abs(spdx.epochSecond - cycloneDx.epochSecond)
        (apart < 60) shouldBe true
    }

    /** The specification permits a BOM with no metadata, and then nothing says when it was made. */
    @Test
    fun `a cyclonedx bom without metadata says no time at all`() {
        val bom = SbomParser.parseCycloneDx("""{"bomFormat":"CycloneDX","specVersion":"1.7","version":1}""")

        Sbom.CycloneDx(bom).timestamp.shouldBeNull()
    }

    @Test
    fun `an spdx document reads its creation time as an instant`() {
        val document =
            SbomParser.parseSpdx(
                """
                {
                  "spdxVersion": "SPDX-2.3",
                  "dataLicense": "CC0-1.0",
                  "SPDXID": "SPDXRef-DOCUMENT",
                  "name": "web-1",
                  "documentNamespace": "https://anchore.com/syft/dir/web-1",
                  "creationInfo": {"created": "2026-09-04T02:00:00Z", "creators": ["Tool: syft-1.51.1"]}
                }
                """.trimIndent(),
            )

        Sbom.Spdx(document).timestamp shouldBe Instant.parse("2026-09-04T02:00:00Z")
    }
}
