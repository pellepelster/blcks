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

/**
 * What the two formats hold about the same package.
 *
 * The two fixtures are one Syft scan written twice, thus every difference between them is a
 * difference between the formats and not between two scans. The table in `README.md` gives the
 * whole comparison, and these tests hold the numbers in it.
 */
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

        // Every external reference of this scan is a CPE name.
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

        // Where SPDX has the maintainer, it is the same person as the CycloneDX publisher.
        val spdxPackage = packages.first { it.originator != null }
        val component = libraries.first { it.name == spdxPackage.name }

        spdxPackage.originator shouldBe SpdxActor.Person("Michael Murphy", "michael@mmurphy.dev")
        component.publisher shouldBe "Michael Murphy <michael@mmurphy.dev>"
    }

    @Test
    fun `only CycloneDX holds free name and value pairs`() {
        libraries.sumOf { it.properties.size } shouldBe 28562

        // SPDX has no place for them, thus Syft writes one string into sourceInfo.
        packages.all { it.sourceInfo != null } shouldBe true
    }

    @Test
    fun `the normalized packages of the two formats agree on what both formats hold`() {
        val fromSpdx = SbomSnapshot.of(spdx).packages.associateBy { it.identity }
        val fromCycloneDx = SbomSnapshot.of(cycloneDx).packages.associateBy { it.identity }

        fromSpdx.keys shouldBe fromCycloneDx.keys

        // The format specific fields are dropped: the identifier has a different form in each
        // format, and the kind, the supplier and the maintainer are in one of the two only.
        fun shared(value: SbomPackage) = value.copy(reference = null, kind = null, supplier = null, author = null)

        fromSpdx.keys.forEach { identity ->
            shared(fromSpdx.getValue(identity)) shouldBe shared(fromCycloneDx.getValue(identity))
        }
    }

    @Test
    fun `both formats hold the CPE names and the licenses of a package`() {
        val fromSpdx = SbomSnapshot.of(spdx).packages.associateBy { it.identity }
        val fromCycloneDx = SbomSnapshot.of(cycloneDx).packages.associateBy { it.identity }

        // SPDX writes 22 CPE names for this package. CycloneDX writes one into `cpe` and the other
        // 21 into `syft:cpe23` properties, and the normalized package joins them again.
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

        // Syft writes the kind into CycloneDX only.
        fromCycloneDx.all { it.kind == SbomPackageKind.LIBRARY } shouldBe true
        fromSpdx.count { it.kind != null } shouldBe 0

        // The maintainer is in the CycloneDX document for every package, and in SPDX for few.
        fromCycloneDx.count { it.author != null } shouldBe 2206
        fromSpdx.count { it.author != null } shouldBe 172

        // Where both hold it, it is the same person, because SPDX writes the same name and email.
        val identity = fromSpdx.first { it.author != null }.identity
        fromSpdx.first { it.identity == identity }.author shouldBe "Michael Murphy <michael@mmurphy.dev>"
        fromCycloneDx.first { it.identity == identity }.author shouldBe "Michael Murphy <michael@mmurphy.dev>"

        // SPDX carries the supplier of those packages, CycloneDX carries none.
        fromSpdx.count { it.supplier != null } shouldBe 172
        fromCycloneDx.count { it.supplier != null } shouldBe 0
    }

    @Test
    fun `turns the SPDX sentinels into a missing value`() {
        val accountsservice =
            SbomSnapshot.of(spdx).packages.first { it.identity == SbomPackageIdentity("accountsservice") }

        // The document holds NOASSERTION in all four fields.
        accountsservice.licenses shouldBe emptyList()
        accountsservice.copyright shouldBe null
        accountsservice.downloadLocation shouldBe null
        accountsservice.supplier shouldBe null
    }

    @Test
    fun `only CycloneDX gives every package a kind`() {
        libraries.all { it.type == CycloneDxComponentType.LIBRARY } shouldBe true

        // SPDX 2.3 has primaryPackagePurpose, but Syft writes it only for the scanned directory.
        packages.count { it.primaryPackagePurpose != null } shouldBe 0
    }
}
