package de.solidblocks.syft

import de.solidblocks.syft.spdx.SpdxActor
import de.solidblocks.syft.spdx.SpdxChecksumAlgorithm
import de.solidblocks.syft.spdx.SpdxCopyrightText
import de.solidblocks.syft.spdx.SpdxDownloadLocation
import de.solidblocks.syft.spdx.SpdxFileType
import de.solidblocks.syft.spdx.SpdxLicenseExpression
import de.solidblocks.syft.spdx.SpdxPackagePurpose
import de.solidblocks.syft.spdx.SpdxRef
import de.solidblocks.syft.spdx.SpdxReferenceCategory
import de.solidblocks.syft.spdx.SpdxReferenceType
import de.solidblocks.syft.spdx.SpdxRelationshipType
import de.solidblocks.syft.spdx.SpdxVersion
import de.solidblocks.syft.spdx.checksum
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldStartWith
import org.junit.jupiter.api.Test
import java.time.Instant

class SpdxParserTest {
    private val document = Fixtures.spdx

    @Test
    fun `reads the document header`() {
        document.spdxVersion shouldBe SpdxVersion.V2_3
        document.spdxVersion.major shouldBe 2
        document.spdxVersion.minor shouldBe 3
        document.dataLicense shouldBe "CC0-1.0"
        document.spdxId shouldBe SpdxRef.DOCUMENT
        document.name shouldBe "/var/lib/dpkg"
        document.documentNamespace shouldStartWith "https://anchore.com/syft/dir/var/lib/dpkg-"
    }

    @Test
    fun `reads who wrote the document, and when`() {
        document.creationInfo.created shouldBe Instant.parse("2026-09-04T18:03:33Z")
        document.creationInfo.licenseListVersion shouldBe "3.28"
        document.creationInfo.creators shouldContainExactly
            listOf(
                SpdxActor.Organization("Anchore, Inc"),
                SpdxActor.Tool("syft-1.51.1"),
            )
        document.creationInfo.tools shouldContainExactly listOf(SpdxActor.Tool("syft-1.51.1"))
    }

    @Test
    fun `reads every package, file and relationship`() {
        document.packages.size shouldBe 2207
        document.files.size shouldBe 5140
        document.relationships.size shouldBe 19167
        document.snippets.shouldBeEmpty()
    }

    @Test
    fun `names the element that the document is about`() {
        document.describedElements shouldContainExactly
            listOf(SpdxRef("SPDXRef-DocumentRoot-Directory--var-lib-dpkg"))

        val root = document.packagesById.getValue(document.describedElements.single())
        root.name shouldBe "/var/lib/dpkg"
        root.primaryPackagePurpose shouldBe SpdxPackagePurpose.FILE
    }

    @Test
    fun `reads a package with its typed fields`() {
        val accountsservice =
            document.packages.single { it.spdxId == SpdxRef("SPDXRef-Package-deb-accountsservice-8bd017b925dc1b31") }

        accountsservice.name shouldBe "accountsservice"
        accountsservice.versionInfo shouldBe "23.13.9-2ubuntu6.1"
        accountsservice.filesAnalyzed shouldBe false
        accountsservice.downloadLocation shouldBe SpdxDownloadLocation.NoAssertion
        accountsservice.supplier shouldBe SpdxActor.NoAssertion
        accountsservice.originator shouldBe null
        accountsservice.licenseConcluded shouldBe SpdxLicenseExpression.NoAssertion
        accountsservice.licenseDeclared shouldBe SpdxLicenseExpression.NoAssertion
        accountsservice.copyrightText shouldBe SpdxCopyrightText.NoAssertion
        accountsservice.sourceInfo.shouldNotBeNull() shouldStartWith "acquired package info from DPKG DB"
    }

    @Test
    fun `reads the person that a package names as its originator`() {
        val package1 = document.packages.first { it.originator != null }

        package1.name shouldBe "adw-gtk3"
        package1.originator shouldBe SpdxActor.Person("Michael Murphy", "michael@mmurphy.dev")

        // Only a few packages of a dpkg scan name a person.
        document.packages.count { it.originator != null } shouldBe 172
    }

    @Test
    fun `reads a CPE name out of an external reference`() {
        val accountsservice =
            document.packages.single { it.spdxId == SpdxRef("SPDXRef-Package-deb-accountsservice-8bd017b925dc1b31") }

        val reference = accountsservice.externalRefs.first()
        reference.referenceCategory shouldBe SpdxReferenceCategory.SECURITY
        reference.referenceType shouldBe SpdxReferenceType.Cpe23

        val cpe = accountsservice.cpes.first()
        cpe.isFormattedString shouldBe true
        cpe.value shouldStartWith "cpe:2.3:a:accountsservice:accountsservice:23.13.9-2ubuntu6.1"

        // This scan read a dpkg directory, thus Syft wrote CPE names and no package URLs.
        accountsservice.purl shouldBe null
    }

    @Test
    fun `reads a file with its checksums and types`() {
        val file = document.files.first { it.fileName == "info/accountsservice.list" }

        file.fileTypes shouldContainExactly listOf(SpdxFileType.TEXT)
        file.checksums.checksum(SpdxChecksumAlgorithm.SHA1)?.checksumValue shouldBe
            "5c2a9cccedec4addc2db7a847a47210feba59ddc"
        file.checksums.checksum(SpdxChecksumAlgorithm.SHA256).shouldNotBeNull()
        file.licenseInfoInFiles shouldContainExactly listOf(SpdxLicenseExpression.NoAssertion)
        file.name shouldBe file.fileName
    }

    @Test
    fun `reads every relationship type of the document`() {
        val counts = document.relationships.groupingBy { it.relationshipType }.eachCount()

        counts shouldBe
            mapOf(
                SpdxRelationshipType.DESCRIBES to 1,
                SpdxRelationshipType.CONTAINS to 2206,
                SpdxRelationshipType.DEPENDENCY_OF to 9594,
                SpdxRelationshipType.OTHER to 7366,
            )
    }

    @Test
    fun `looks an element up by its identifier`() {
        val relationship = document.relationships.first { it.relationshipType == SpdxRelationshipType.CONTAINS }

        document.element(relationship.spdxElementId).shouldNotBeNull()
        document.element(relationship.relatedSpdxElement).shouldNotBeNull()
        document.element(SpdxRef("SPDXRef-does-not-exist")) shouldBe null
    }

    @Test
    fun `writes the document back and reads the same document again`() {
        SbomParser.parseSpdx(SbomParser.write(document)) shouldBe document
    }

    @Test
    fun `finds the packages that a package depends on`() {
        val dependencies =
            document.relationships
                .filter { it.relationshipType == SpdxRelationshipType.DEPENDENCY_OF }
                .map { it.spdxElementId }

        dependencies.forEach { document.packagesById.keys shouldContain it }
    }
}
