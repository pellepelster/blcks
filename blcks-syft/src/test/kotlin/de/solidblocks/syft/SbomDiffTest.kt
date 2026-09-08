package de.solidblocks.syft

import de.solidblocks.syft.diff.SbomDiff
import de.solidblocks.syft.diff.SbomPackageIdentity
import de.solidblocks.syft.diff.SbomPackageKind
import de.solidblocks.syft.diff.SbomSnapshot
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Instant

/**
 * The three Debian 13.6 scans give a diff of every kind: the upgrade changes two versions, and the
 * install and the purge add three packages and remove one.
 */
class SbomDiffTest {
    private val before = SbomSnapshot.of(Fixtures.spdxOf(Fixtures.DEBIAN13_BEFORE_SPDX))
    private val upgraded = SbomSnapshot.of(Fixtures.spdxOf(Fixtures.DEBIAN13_UPGRADED_SPDX))
    private val changed = SbomSnapshot.of(Fixtures.spdxOf(Fixtures.DEBIAN13_CHANGED_SPDX))

    @Test
    fun `reads the packages of a snapshot without the element that the document is about`() {
        before.packages.size shouldBe 78
        before.packages.none { it.name == "/var/lib/dpkg" } shouldBe true
        before.timestamp shouldBe Instant.parse("2026-09-04T18:28:41Z")
    }

    @Test
    fun `reports the two versions that apt dist-upgrade changed`() {
        val diff = SbomDiff.between(before, upgraded)

        diff.added.shouldBeEmpty()
        diff.removed.shouldBeEmpty()
        diff.unchanged shouldBe 76

        diff.changed.map { Triple(it.name, it.previousVersion, it.currentVersion) } shouldContainExactly
            listOf(
                Triple("libssl3t64", "3.5.6-1~deb13u2", "3.5.7-1~deb13u2"),
                Triple("openssl-provider-legacy", "3.5.6-1~deb13u2", "3.5.7-1~deb13u2"),
            )
    }

    @Test
    fun `names the two snapshots that were compared, and when each was taken`() {
        val diff = SbomDiff.between(before, upgraded)

        diff.previous.format shouldBe SbomFormat.SPDX
        diff.previous.timestamp shouldBe Instant.parse("2026-09-04T18:28:41Z")
        diff.previous.name shouldBe "/var/lib/dpkg"
        diff.previous.identifier shouldBe before.info.identifier

        diff.current.timestamp shouldBe Instant.parse("2026-09-04T18:29:09Z")

        // The two scans are two documents, thus they do not share a namespace.
        (diff.previous.identifier == diff.current.identifier) shouldBe false
    }

    @Test
    fun `reports added, removed and changed packages together`() {
        val diff = SbomDiff.between(before, changed)

        diff.added.map { it.name to it.version } shouldContainExactly
            listOf(
                "jq" to "1.7.1-6+deb13u3",
                "libjq1" to "1.7.1-6+deb13u3",
                "libonig5" to "6.9.9-1+b1",
            )
        diff.removed.map { it.name to it.version } shouldContainExactly listOf("tzdata" to "2026b-0+deb13u1")
        diff.changed.map { it.name } shouldContainExactly listOf("libssl3t64", "openssl-provider-legacy")
        diff.unchanged shouldBe 75
        diff.isEmpty shouldBe false
    }

    @Test
    fun `carries the whole package on both sides of a change`() {
        val change = SbomDiff.between(before, upgraded).changed.first()

        change.identity shouldBe SbomPackageIdentity("libssl3t64")
        change.previous.name shouldBe "libssl3t64"
        change.previous.version shouldBe "3.5.6-1~deb13u2"
        change.current.version shouldBe "3.5.7-1~deb13u2"
    }

    @Test
    fun `an added package carries the information that both formats hold`() {
        val jq = SbomDiff.between(before, changed).added.first { it.name == "jq" }

        jq.version shouldBe "1.7.1-6+deb13u3"
        jq.reference shouldBe "SPDXRef-Package-deb-jq-9c1d79298a8e71e6"
        jq.cpes.map { it.value } shouldContainExactly
            listOf("""cpe:2.3:a:jq:jq:1.7.1-6\+deb13u3:*:*:*:*:*:*:*""")

        // The SPDX document holds NOASSERTION for all of these.
        jq.licenses shouldBe emptyList()
        jq.supplier shouldBe null
        jq.downloadLocation shouldBe null
    }

    @Test
    fun `a diff of the CycloneDX documents carries the maintainer and the kind`() {
        val diff =
            SbomDiff.between(
                SbomSnapshot.of(Fixtures.cycloneDxOf(Fixtures.DEBIAN13_BEFORE_CYCLONE_DX)),
                SbomSnapshot.of(Fixtures.cycloneDxOf(Fixtures.DEBIAN13_CHANGED_CYCLONE_DX)),
            )

        val jq = diff.added.first { it.name == "jq" }
        jq.author shouldBe "ChangZhuo Chen (陳昌倬) <czchen@debian.org>"
        jq.kind shouldBe SbomPackageKind.LIBRARY
        jq.reference shouldBe "9c1d79298a8e71e6"

        // The same change as the SPDX documents give.
        diff.removed.map { it.name } shouldContainExactly listOf("tzdata")
        diff.changed.map { it.name } shouldContainExactly listOf("libssl3t64", "openssl-provider-legacy")
    }

    @Test
    fun `reports a removed package when the older snapshot is the newer one`() {
        val diff = SbomDiff.between(changed, before)

        diff.removed.map { it.name } shouldContainExactly listOf("jq", "libjq1", "libonig5")
        diff.added.map { it.name } shouldContainExactly listOf("tzdata")
    }

    @Test
    fun `reports nothing for a snapshot against itself`() {
        val diff = SbomDiff.between(before, before)

        diff.isEmpty shouldBe true
        diff.unchanged shouldBe 78
    }

    @Test
    fun `compares an SPDX snapshot with a CycloneDX snapshot of the same scan`() {
        val spdx = SbomSnapshot.of(Fixtures.spdxOf(Fixtures.DEBIAN13_CHANGED_SPDX))
        val cycloneDx = SbomSnapshot.of(Fixtures.cycloneDxOf(Fixtures.DEBIAN13_CHANGED_CYCLONE_DX))

        val diff = SbomDiff.between(spdx, cycloneDx)

        diff.isEmpty shouldBe true
        diff.previous.format shouldBe SbomFormat.SPDX
        diff.current.format shouldBe SbomFormat.CYCLONE_DX
    }

    @Test
    fun `compares the two formats of the large workstation scan`() {
        val diff = SbomDiff.between(SbomSnapshot.of(Fixtures.spdx), SbomSnapshot.of(Fixtures.cycloneDx))

        diff.isEmpty shouldBe true
        diff.unchanged shouldBe 2206
    }

    @Test
    fun `compares two parsed documents of different formats`() {
        val diff =
            SbomDiff.between(
                Sbom.Spdx(Fixtures.spdxOf(Fixtures.DEBIAN13_BEFORE_SPDX)),
                Sbom.CycloneDx(Fixtures.cycloneDxOf(Fixtures.DEBIAN13_CHANGED_CYCLONE_DX)),
            )

        diff.added.map { it.name } shouldContainExactly listOf("jq", "libjq1", "libonig5")
        diff.removed.map { it.name } shouldContainExactly listOf("tzdata")
        diff.changed.size shouldBe 2
    }

    @Test
    fun `names a package by its name where the document holds no package URL`() {
        // Syft writes CPE names and no package URLs for a dpkg directory scan.
        before.packages.all { it.purl == null } shouldBe true
        before.packages.map { it.identity } shouldContain SbomPackageIdentity("tzdata")
    }
}
