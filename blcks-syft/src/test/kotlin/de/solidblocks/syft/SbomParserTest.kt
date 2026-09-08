package de.solidblocks.syft

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test

class SbomParserTest {
    @Test
    fun `names the format of a document`() {
        SbomParser.detectFormat(Fixtures.text(Fixtures.DEBIAN13_BEFORE_SPDX)) shouldBe SbomFormat.SPDX
        SbomParser.detectFormat(Fixtures.text(Fixtures.DEBIAN13_BEFORE_CYCLONE_DX)) shouldBe SbomFormat.CYCLONE_DX
        SbomParser.detectFormat("""{"name": "not an SBOM"}""") shouldBe null
    }

    @Test
    fun `names the format from the field that comes first`() {
        SbomParser.detectFormat("""{"bomFormat":"CycloneDX","specVersion":"1.7"}""") shouldBe SbomFormat.CYCLONE_DX
        SbomParser.detectFormat("""{"specVersion":"1.7","bomFormat":"CycloneDX"}""") shouldBe SbomFormat.CYCLONE_DX
        SbomParser.detectFormat("""{"SPDXID":"SPDXRef-DOCUMENT","spdxVersion":"SPDX-2.3"}""") shouldBe SbomFormat.SPDX
    }

    @Test
    fun `reads a document of either format`() {
        val spdx = SbomParser.parse(Fixtures.text(Fixtures.DEBIAN13_BEFORE_SPDX))
        val cycloneDx = SbomParser.parse(Fixtures.text(Fixtures.DEBIAN13_BEFORE_CYCLONE_DX))

        spdx.format shouldBe SbomFormat.SPDX
        cycloneDx.format shouldBe SbomFormat.CYCLONE_DX

        // The sealed type gives the format specific document without a cast.
        when (spdx) {
            is Sbom.Spdx -> spdx.document.packages.size shouldBe 79
            is Sbom.CycloneDx -> error("the document is SPDX")
        }
        when (cycloneDx) {
            is Sbom.CycloneDx -> cycloneDx.bom.allComponents.size shouldBe 279
            is Sbom.Spdx -> error("the document is CycloneDX")
        }
    }

    @Test
    fun `reads a document from a stream`() {
        SbomParser.parse(Fixtures.stream(Fixtures.DEBIAN13_BEFORE_SPDX)).format shouldBe SbomFormat.SPDX
        SbomParser.parseSpdx(Fixtures.stream(Fixtures.DEBIAN13_BEFORE_SPDX)).packages.size shouldBe 79
        SbomParser.parseCycloneDx(Fixtures.stream(Fixtures.DEBIAN13_BEFORE_CYCLONE_DX)).components.size shouldBe 279
    }

    @Test
    fun `refuses a document that is neither SPDX nor CycloneDX`() {
        val failure = shouldThrow<SbomParseException> { SbomParser.parse("""{"name": "not an SBOM"}""") }

        failure.message shouldContain "neither SPDX nor CycloneDX"
    }

    @Test
    fun `names the field and the value that it cannot read`() {
        val document =
            """
            {
              "spdxVersion": "SPDX-2.3", "dataLicense": "CC0-1.0", "SPDXID": "SPDXRef-DOCUMENT",
              "name": "test", "documentNamespace": "urn:test",
              "creationInfo": {"created": "2026-09-04T18:03:33Z", "creators": ["Tool: syft-1.51.1"]},
              "relationships": [
                {"spdxElementId": "SPDXRef-A", "relatedSpdxElement": "SPDXRef-B",
                 "relationshipType": "MADE_UP_TYPE"}
              ]
            }
            """.trimIndent()

        val failure = shouldThrow<SbomParseException> { SbomParser.parse(document) }

        failure.message shouldContain "MADE_UP_TYPE"
        failure.message shouldContain "SpdxRelationshipType"
    }

    @Test
    fun `reads a document that holds fields it does not know`() {
        val document =
            """
            {
              "spdxVersion": "SPDX-2.3", "dataLicense": "CC0-1.0", "SPDXID": "SPDXRef-DOCUMENT",
              "name": "test", "documentNamespace": "urn:test", "somethingFromANewerVersion": {"a": 1},
              "creationInfo": {"created": "2026-09-04T18:03:33Z", "creators": ["Tool: syft-1.51.1"]}
            }
            """.trimIndent()

        SbomParser.parseSpdx(document).name shouldBe "test"
    }

    @Test
    fun `refuses a value class value that breaks its rule`() {
        val document =
            """
            {
              "spdxVersion": "2.3", "dataLicense": "CC0-1.0", "SPDXID": "SPDXRef-DOCUMENT",
              "name": "test", "documentNamespace": "urn:test",
              "creationInfo": {"created": "2026-09-04T18:03:33Z", "creators": ["Tool: syft-1.51.1"]}
            }
            """.trimIndent()

        val failure = shouldThrow<SbomParseException> { SbomParser.parseSpdx(document) }

        failure.message shouldContain "SPDX version must start with"
    }
}
