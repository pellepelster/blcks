package de.solidblocks.syft

import de.solidblocks.syft.cyclonedx.BomRef
import de.solidblocks.syft.cyclonedx.CycloneDxComponentType
import de.solidblocks.syft.cyclonedx.CycloneDxHashAlgorithm
import de.solidblocks.syft.cyclonedx.CycloneDxSpecVersion
import de.solidblocks.syft.cyclonedx.CycloneDxTools
import de.solidblocks.syft.cyclonedx.hash
import de.solidblocks.syft.cyclonedx.properties
import de.solidblocks.syft.cyclonedx.property
import de.solidblocks.syft.spdx.SpdxLicenseId
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldStartWith
import org.junit.jupiter.api.Test
import java.time.OffsetDateTime

class CycloneDxParserTest {
    private val bom = Fixtures.cycloneDx

    @Test
    fun `reads the BOM header`() {
        bom.bomFormat shouldBe "CycloneDX"
        bom.specVersion shouldBe CycloneDxSpecVersion.V1_7
        bom.specVersion.major shouldBe 1
        bom.specVersion.minor shouldBe 7
        bom.version shouldBe 1
        bom.schema shouldBe "http://cyclonedx.org/schema/bom-1.7.schema.json"
        bom.serialNumber
            .shouldNotBeNull()
            .uuid
            .toString() shouldBe "f71c89cb-5754-45b9-8b1f-cbb0f1136441"
    }

    @Test
    fun `reads who wrote the BOM, and when`() {
        val metadata = bom.metadata.shouldNotBeNull()

        metadata.timestamp shouldBe OffsetDateTime.parse("2026-09-04T20:03:12+02:00")

        val tools = metadata.tools.shouldNotBeNull()
        tools.names shouldContainExactly listOf("syft")

        val syft = (tools as CycloneDxTools.Modern).components.single()
        syft.type shouldBe CycloneDxComponentType.APPLICATION
        syft.version shouldBe "1.51.1"
        syft.author shouldBe "anchore"
    }

    @Test
    fun `names the thing that the BOM is about`() {
        val component =
            bom.metadata
                .shouldNotBeNull()
                .component
                .shouldNotBeNull()

        component.type shouldBe CycloneDxComponentType.FILE
        component.name shouldBe "/var/lib/dpkg"
        component.bomRef shouldBe BomRef("d9ec10b9e21ce9f0")
    }

    @Test
    fun `reads every component`() {
        bom.components.size shouldBe 7346
        bom.allComponents.size shouldBe 7346
        bom.componentsByRef.size shouldBe 7346

        val byType = bom.allComponents.groupingBy { it.type }.eachCount()
        byType shouldBe
            mapOf(
                CycloneDxComponentType.LIBRARY to 2206,
                CycloneDxComponentType.FILE to 5140,
            )
    }

    @Test
    fun `reads a library component with its typed fields`() {
        val accountsservice = bom.componentsByRef.getValue(BomRef("8bd017b925dc1b31"))

        accountsservice.type shouldBe CycloneDxComponentType.LIBRARY
        accountsservice.name shouldBe "accountsservice"
        accountsservice.version shouldBe "23.13.9-2ubuntu6.1"
        accountsservice.publisher shouldBe "Ubuntu Developers <ubuntu-devel-discuss@lists.ubuntu.com>"
        accountsservice.cpe.shouldNotBeNull().value shouldStartWith "cpe:2.3:a:accountsservice:accountsservice:"

        // This scan read a dpkg directory, thus Syft wrote CPE names and no package URLs.
        accountsservice.purl shouldBe null
    }

    @Test
    fun `reads the properties that Syft writes on a component`() {
        val accountsservice = bom.componentsByRef.getValue(BomRef("8bd017b925dc1b31"))

        accountsservice.properties.property("syft:package:foundBy") shouldBe "dpkg-db-cataloger"
        accountsservice.properties.property("syft:package:type") shouldBe "deb"
        accountsservice.properties.property("syft:package:metadataType") shouldBe "dpkg-db-entry"
        accountsservice.properties.property("syft:location:0:path") shouldBe "/status"
        accountsservice.properties.property("syft:metadata:installedSize") shouldBe "524"
        accountsservice.properties.count { it.name.startsWith("syft:location:") } shouldBe 7
        accountsservice.properties.properties("syft:package:type") shouldContainExactly listOf("deb")
        accountsservice.properties.property("syft:does:not:exist") shouldBe null
    }

    @Test
    fun `reads the hashes of a file component`() {
        val file = bom.componentsByRef.getValue(BomRef("b212df7b85032580"))

        file.type shouldBe CycloneDxComponentType.FILE
        file.name shouldBe "/var/lib/dpkg/info/accountsservice.list"
        file.hashes.hash(CycloneDxHashAlgorithm.SHA_1)?.content shouldBe "5c2a9cccedec4addc2db7a847a47210feba59ddc"
        file.hashes.hash(CycloneDxHashAlgorithm.SHA_256)?.content shouldBe
            "49490f0df7f3e0fd7da7953d20affd4b46c14806335e605662816e9adda9e7dc"
    }

    @Test
    fun `reads a single license of a component`() {
        val licensed = bom.allComponents.filter { it.licenses.isNotEmpty() }

        licensed.size shouldBe 3
        licensed.flatMap { it.singleLicenses }.mapNotNull { it.id } shouldContainExactly
            listOf(SpdxLicenseId("MIT"), SpdxLicenseId("MIT"), SpdxLicenseId("AGPL-3.0-only"))
    }

    @Test
    fun `reads the dependencies and resolves them to components`() {
        bom.dependencies.size shouldBe 1966

        val first = bom.dependencies.first { it.dependsOn.isNotEmpty() }
        first.ref shouldBe BomRef("0015bfec5ae4c4ad")
        first.dependsOn.size shouldBe 6

        // Every identifier of a dependency entry points at a component of this BOM.
        bom.dependenciesOf(first.ref).size shouldBe first.dependsOn.size
    }

    @Test
    fun `writes the BOM back and reads the same BOM again`() {
        SbomParser.parseCycloneDx(SbomParser.write(bom)) shouldBe bom
    }

    private infix fun <T> Collection<T>.shouldContainAllOf(other: Collection<T>) = other.forEach { it shouldBeIn this }

    private infix fun <T> T.shouldBeIn(collection: Collection<T>) = collection.contains(this) shouldBe true
}
