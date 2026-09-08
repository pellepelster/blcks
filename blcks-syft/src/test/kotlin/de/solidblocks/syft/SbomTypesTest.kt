package de.solidblocks.syft

import de.solidblocks.syft.cyclonedx.CycloneDxLicenseAcknowledgement
import de.solidblocks.syft.cyclonedx.CycloneDxLicenseChoice
import de.solidblocks.syft.cyclonedx.CycloneDxLifecycle
import de.solidblocks.syft.cyclonedx.CycloneDxSpecVersion
import de.solidblocks.syft.cyclonedx.CycloneDxTools
import de.solidblocks.syft.spdx.SpdxActor
import de.solidblocks.syft.spdx.SpdxCopyrightText
import de.solidblocks.syft.spdx.SpdxDownloadLocation
import de.solidblocks.syft.spdx.SpdxLicenseExpression
import de.solidblocks.syft.spdx.SpdxLicenseId
import de.solidblocks.syft.spdx.SpdxPackagePurpose
import de.solidblocks.syft.spdx.SpdxPointer
import de.solidblocks.syft.spdx.SpdxRange
import de.solidblocks.syft.spdx.SpdxRef
import de.solidblocks.syft.spdx.SpdxReferenceCategory
import de.solidblocks.syft.spdx.SpdxReferenceType
import de.solidblocks.syft.spdx.SpdxVersion
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.serializer
import org.junit.jupiter.api.Test

/**
 * The types that keep a value out of a plain `String`, and the shapes that the two specifications
 * changed between versions.
 */
class SbomTypesTest {
    private val json = SbomParser.json

    @Test
    fun `reads an SPDX actor as a person, an organization or a tool`() {
        decode<SpdxActor>(""""Person: Michael Murphy (michael@mmurphy.dev)"""") shouldBe
            SpdxActor.Person("Michael Murphy", "michael@mmurphy.dev")
        decode<SpdxActor>(""""Organization: Anchore, Inc"""") shouldBe SpdxActor.Organization("Anchore, Inc")
        decode<SpdxActor>(""""Tool: syft-1.51.1"""") shouldBe SpdxActor.Tool("syft-1.51.1")
        decode<SpdxActor>(""""NOASSERTION"""") shouldBe SpdxActor.NoAssertion
    }

    @Test
    fun `writes an SPDX actor back the way it was written`() {
        listOf(
            """"Person: Michael Murphy (michael@mmurphy.dev)"""",
            """"Organization: Anchore, Inc"""",
            """"Tool: syft-1.51.1"""",
            """"NOASSERTION"""",
        ).forEach { json.encodeToString(SpdxActor.serializer(), decode(it)) shouldBe it }
    }

    @Test
    fun `refuses an SPDX actor without a prefix`() {
        val failure = shouldThrow<SerializationException> { decode<SpdxActor>(""""Michael Murphy"""") }

        failure.message shouldContain "not an SPDX actor"
    }

    @Test
    fun `keeps the SPDX sentinels out of the data`() {
        decode<SpdxLicenseExpression>(""""NOASSERTION"""") shouldBe SpdxLicenseExpression.NoAssertion
        decode<SpdxLicenseExpression>(""""NONE"""") shouldBe SpdxLicenseExpression.None
        decode<SpdxLicenseExpression>(""""MIT"""") shouldBe SpdxLicenseExpression.Expression("MIT")

        decode<SpdxDownloadLocation>(""""NOASSERTION"""") shouldBe SpdxDownloadLocation.NoAssertion
        decode<SpdxDownloadLocation>(""""https://example.com/a.tar.gz"""") shouldBe
            SpdxDownloadLocation.Location("https://example.com/a.tar.gz")

        decode<SpdxCopyrightText>(""""NONE"""") shouldBe SpdxCopyrightText.None
        decode<SpdxCopyrightText>(""""Copyright 2026 Someone"""") shouldBe
            SpdxCopyrightText.Text("Copyright 2026 Someone")
    }

    @Test
    fun `names the single license of an expression`() {
        val single = decode<SpdxLicenseExpression>(""""MIT"""") as SpdxLicenseExpression.Expression
        single.singleLicenseId shouldBe SpdxLicenseId("MIT")

        val joined = decode<SpdxLicenseExpression>(""""MIT OR Apache-2.0"""") as SpdxLicenseExpression.Expression
        joined.singleLicenseId shouldBe null
    }

    @Test
    fun `reads a reference category that an older document spells with an underscore`() {
        decode<SpdxReferenceCategory>(""""PACKAGE-MANAGER"""") shouldBe SpdxReferenceCategory.PACKAGE_MANAGER
        decode<SpdxReferenceCategory>(""""PACKAGE_MANAGER"""") shouldBe SpdxReferenceCategory.PACKAGE_MANAGER
        decode<SpdxPackagePurpose>(""""OPERATING-SYSTEM"""") shouldBe SpdxPackagePurpose.OPERATING_SYSTEM
        decode<SpdxPackagePurpose>(""""OPERATING_SYSTEM"""") shouldBe SpdxPackagePurpose.OPERATING_SYSTEM

        // The value is written back in the spelling of the newer specification.
        json.encodeToString(SpdxReferenceCategory.serializer(), SpdxReferenceCategory.PACKAGE_MANAGER) shouldBe
            """"PACKAGE-MANAGER""""
    }

    @Test
    fun `keeps an external reference type that it does not know`() {
        decode<SpdxReferenceType>(""""cpe23Type"""") shouldBe SpdxReferenceType.Cpe23
        decode<SpdxReferenceType>(""""purl"""") shouldBe SpdxReferenceType.Purl
        decode<SpdxReferenceType>(""""something-new"""") shouldBe SpdxReferenceType.Other("something-new")
    }

    @Test
    fun `reads a snippet pointer as a byte offset or as a line number`() {
        val ranges =
            json.decodeFromString(
                ListSerializer(SpdxRange.serializer()),
                """
                [
                  {"startPointer": {"reference": "SPDXRef-File", "offset": 310},
                   "endPointer": {"reference": "SPDXRef-File", "offset": 420}},
                  {"startPointer": {"reference": "SPDXRef-File", "lineNumber": 5},
                   "endPointer": {"reference": "SPDXRef-File", "lineNumber": 23}}
                ]
                """.trimIndent(),
            )

        ranges[0].isByteRange shouldBe true
        ranges[0].startPointer shouldBe SpdxPointer.ByteOffset(SpdxRef("SPDXRef-File"), 310)
        ranges[1].isByteRange shouldBe false
        ranges[1].endPointer shouldBe SpdxPointer.LineNumber(SpdxRef("SPDXRef-File"), 23)
    }

    @Test
    fun `compares two SPDX versions`() {
        (SpdxVersion.V2_2 < SpdxVersion.V2_3) shouldBe true
        SpdxVersion("SPDX-2.3") shouldBe SpdxVersion.V2_3
        shouldThrow<IllegalArgumentException> { SpdxVersion("2.3") }
    }

    @Test
    fun `refuses an identifier that is not a package URL or a CPE name`() {
        Purl("pkg:deb/ubuntu/curl@8.5.0").type shouldBe "deb"
        Purl.parseOrNull("not a purl") shouldBe null
        shouldThrow<IllegalArgumentException> { Purl("not a purl") }

        Cpe("cpe:2.3:a:jq:jq:1.7.1:*:*:*:*:*:*:*").isFormattedString shouldBe true
        Cpe("cpe:/a:jq:jq:1.7.1").isFormattedString shouldBe false
        shouldThrow<IllegalArgumentException> { Cpe("jq") }
    }

    @Test
    fun `reads the tools of a BOM in both shapes`() {
        val legacy =
            decode<CycloneDxTools>("""[{"vendor": "anchore", "name": "syft", "version": "1.51.1"}]""")
        legacy shouldBe
            CycloneDxTools.Legacy(
                listOf(
                    de.solidblocks.syft.cyclonedx
                        .CycloneDxTool("anchore", "syft", "1.51.1"),
                ),
            )
        legacy.names shouldBe listOf("syft")

        val modern =
            decode<CycloneDxTools>("""{"components": [{"type": "application", "name": "syft", "version": "1.51.1"}]}""")
        (modern is CycloneDxTools.Modern) shouldBe true
        modern.names shouldBe listOf("syft")
    }

    @Test
    fun `writes the tools of a BOM back in the shape that it read`() {
        val legacy = """[{"vendor":"anchore","name":"syft","version":"1.51.1"}]"""
        json.encodeToString(CycloneDxTools.serializer(), decode(legacy)) shouldBe legacy

        val modern = """{"components":[{"type":"application","name":"syft","version":"1.51.1"}]}"""
        json.encodeToString(CycloneDxTools.serializer(), decode(modern)) shouldBe modern
    }

    @Test
    fun `reads a license entry as a single license or as an expression`() {
        val single = decode<CycloneDxLicenseChoice>("""{"license": {"id": "MIT"}}""")
        single shouldBe
            CycloneDxLicenseChoice.Single(
                de.solidblocks.syft.cyclonedx
                    .CycloneDxLicense(id = SpdxLicenseId("MIT")),
            )

        val expression =
            decode<CycloneDxLicenseChoice>("""{"expression": "MIT OR Apache-2.0", "acknowledgement": "declared"}""")
        expression shouldBe
            CycloneDxLicenseChoice.Expression(
                "MIT OR Apache-2.0",
                acknowledgement = CycloneDxLicenseAcknowledgement.DECLARED,
            )
    }

    @Test
    fun `reads a lifecycle as a known phase or as a named one`() {
        decode<CycloneDxLifecycle>("""{"phase": "build"}""") shouldBe CycloneDxLifecycle.Phase("build")
        decode<CycloneDxLifecycle>("""{"name": "internal release", "description": "a build for the team"}""") shouldBe
            CycloneDxLifecycle.Named("internal release", "a build for the team")
    }

    @Test
    fun `compares two CycloneDX specification versions`() {
        (CycloneDxSpecVersion.V1_5 < CycloneDxSpecVersion.V1_7) shouldBe true
        CycloneDxSpecVersion("1.8").minor shouldBe 8
        shouldThrow<IllegalArgumentException> { CycloneDxSpecVersion("one") }
    }

    private inline fun <reified T> decode(text: String): T = json.decodeFromString(serializer(), text)
}
