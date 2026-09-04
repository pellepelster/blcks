package de.solidblocks.syft

import de.solidblocks.syft.cyclonedx.CycloneDxComponentType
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
    fun `only CycloneDX gives every package a kind`() {
        libraries.all { it.type == CycloneDxComponentType.LIBRARY } shouldBe true

        // SPDX 2.3 has primaryPackagePurpose, but Syft writes it only for the scanned directory.
        packages.count { it.primaryPackagePurpose != null } shouldBe 0
    }
}
