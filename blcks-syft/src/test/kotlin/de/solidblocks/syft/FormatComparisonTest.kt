package de.solidblocks.syft

import de.solidblocks.syft.cyclonedx.CycloneDxComponentType
import de.solidblocks.syft.diff.SbomPackage
import de.solidblocks.syft.diff.SbomPackageIdentity
import de.solidblocks.syft.diff.SbomPackageKind
import de.solidblocks.syft.diff.SbomSnapshot
import de.solidblocks.syft.spdx.SpdxActor
import de.solidblocks.syft.spdx.SpdxReferenceType
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class FormatComparisonTest {
    private val spdx = Fixtures.spdx
    private val cycloneDx = Fixtures.cycloneDx

    private val packages = spdx.packages.filterNot { it.spdxId in spdx.describedElements }
    private val libraries = cycloneDx.allComponents.filter { it.type == CycloneDxComponentType.LIBRARY }

    @Test
    fun `both formats hold the same packages with the same versions`() {
        packages.size shouldBe 2206
        libraries.size shouldBe 2206

        packages.map { it.name to it.versionInfo }.toSet() shouldBe
            libraries.map { it.name to it.version }.toSet()
    }

    @Test
    fun `SPDX holds every CPE name and CycloneDX holds one, with the others as properties`() {
        val externalRefs = packages.sumOf { it.externalRefs.size }
        val cpes = libraries.count { it.cpe != null }
        val cpeProperties = libraries.sumOf { component -> component.properties.count { it.name == "syft:cpe23" } }

        packages.flatMap { it.externalRefs }.all { it.referenceType == SpdxReferenceType.Cpe23 } shouldBe true

        externalRefs shouldBe 12846
        cpes shouldBe 2206
        cpeProperties shouldBe 10640
        cpes + cpeProperties shouldBe externalRefs
    }

    @Test
    fun `CycloneDX holds the maintainer for every package and SPDX holds it for few`() {
        libraries.count { it.publisher != null } shouldBe 2206
        packages.count { it.originator != null } shouldBe 172

        val spdxPackage = packages.first { it.originator != null }
        val component = libraries.first { it.name == spdxPackage.name }

        spdxPackage.originator shouldBe SpdxActor.Person("Michael Murphy", "michael@mmurphy.dev")
        component.publisher shouldBe "Michael Murphy <michael@mmurphy.dev>"
    }

    @Test
    fun `only CycloneDX holds free name and value pairs`() {
        libraries.sumOf { it.properties.size } shouldBe 28562

        packages.all { it.sourceInfo != null } shouldBe true
    }

    @Test
    fun `the normalized packages of the two formats agree on what both formats hold`() {
        val fromSpdx = SbomSnapshot.of(spdx).packages.associateBy { it.identity }
        val fromCycloneDx = SbomSnapshot.of(cycloneDx).packages.associateBy { it.identity }

        fromSpdx.keys shouldBe fromCycloneDx.keys

        fun shared(value: SbomPackage) = value.copy(reference = null, kind = null, supplier = null, author = null)

        fromSpdx.keys.forEach { identity ->
            shared(fromSpdx.getValue(identity)) shouldBe shared(fromCycloneDx.getValue(identity))
        }
    }

    @Test
    fun `both formats hold the CPE names and the licenses of a package`() {
        val fromSpdx = SbomSnapshot.of(spdx).packages.associateBy { it.identity }
        val fromCycloneDx = SbomSnapshot.of(cycloneDx).packages.associateBy { it.identity }

        val compiler = SbomPackageIdentity("cpp-13-x86-64-linux-gnu")
        fromSpdx.getValue(compiler).cpes.size shouldBe 22
        fromCycloneDx.getValue(compiler).cpes shouldBe fromSpdx.getValue(compiler).cpes

        val accountsservice = SbomPackageIdentity("accountsservice")
        fromSpdx.getValue(accountsservice).cpes.size shouldBe 1
        fromCycloneDx.getValue(accountsservice).cpes shouldBe fromSpdx.getValue(accountsservice).cpes

        val licensed = fromSpdx.values.filter { it.licenses.isNotEmpty() }
        licensed.map { it.name to it.licenses }.sortedBy { it.first } shouldBe
            listOf(
                "gh" to listOf("MIT"),
                "mise" to listOf("MIT"),
                "signal-desktop" to listOf("AGPL-3.0-only"),
            )
    }

    @Test
    fun `the normalized package keeps the kind and the maintainer that only one format holds`() {
        val fromSpdx = SbomSnapshot.of(spdx).packages
        val fromCycloneDx = SbomSnapshot.of(cycloneDx).packages

        fromCycloneDx.all { it.kind == SbomPackageKind.LIBRARY } shouldBe true
        fromSpdx.count { it.kind != null } shouldBe 0

        fromCycloneDx.count { it.author != null } shouldBe 2206
        fromSpdx.count { it.author != null } shouldBe 172

        val identity = fromSpdx.first { it.author != null }.identity
        fromSpdx.first { it.identity == identity }.author shouldBe "Michael Murphy <michael@mmurphy.dev>"
        fromCycloneDx.first { it.identity == identity }.author shouldBe "Michael Murphy <michael@mmurphy.dev>"

        fromSpdx.count { it.supplier != null } shouldBe 172
        fromCycloneDx.count { it.supplier != null } shouldBe 0
    }

    @Test
    fun `turns the SPDX sentinels into a missing value`() {
        val accountsservice =
            SbomSnapshot.of(spdx).packages.first { it.identity == SbomPackageIdentity("accountsservice") }

        accountsservice.licenses shouldBe emptyList()
        accountsservice.copyright shouldBe null
        accountsservice.downloadLocation shouldBe null
        accountsservice.supplier shouldBe null
    }

    @Test
    fun `only CycloneDX gives every package a kind`() {
        libraries.all { it.type == CycloneDxComponentType.LIBRARY } shouldBe true

        packages.count { it.primaryPackagePurpose != null } shouldBe 0
    }
}
