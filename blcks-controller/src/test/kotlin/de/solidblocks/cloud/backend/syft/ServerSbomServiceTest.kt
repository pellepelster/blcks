package de.solidblocks.cloud.backend.syft

import de.solidblocks.base.entities.ServerId
import de.solidblocks.base.entities.ServerName
import de.solidblocks.base.entities.ServerResourceId
import de.solidblocks.base.entities.ServerTypeId
import de.solidblocks.base.entities.ServerTypeName
import de.solidblocks.cloud.model.references.ServerTypeEntityReference
import de.solidblocks.cloud.model.servers.BaseServerEntity
import de.solidblocks.cloud.model.servers.ServerEntity
import de.solidblocks.cloud.model.syft.ServerSyftReportEntity
import de.solidblocks.cloud.model.syft.ServerSyftReportsRepository
import de.solidblocks.cloud.model.syft.SyftReportType
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.time.Instant
import java.util.UUID

/**
 * The reading side of the SBOMs: which report of a machine is read, what a search keeps, and how a
 * page is cut. The documents are written here rather than taken from a fixture, so a test says
 * which packages it expects to see.
 */
class ServerSbomServiceTest {
    private val repository = mock(ServerSyftReportsRepository::class.java)

    // the real cache: without a spring proxy it is the parse it wraps, which is what is under test
    private val service = ServerSbomService(repository, SbomSnapshotCache())

    private val web = server("web-1")
    private val db = server("db-1")

    @Test
    fun `lists what the machine reported, ordered by package name`() {
        reported(web, "zlib" to "1.3", "bash" to "5.2", "openssl" to "3.5")

        val page = service.packages(listOf(web))

        page.entries.map { it.sbomPackage.name } shouldContainExactly listOf("bash", "openssl", "zlib")
        page.total shouldBe 3
        page.entries.map { it.server.name.name }.toSet() shouldBe setOf("web-1")
    }

    /** Only the newest scan is read; the repository is the one that decides which that is. */
    @Test
    fun `reads only the report the machine made last`() {
        `when`(repository.latest(web.id)).thenReturn(report(NOW, "jq" to "1.8"))

        service.packages(listOf(web)).entries.map { it.sbomPackage.name } shouldContainExactly listOf("jq")
    }

    @Test
    fun `covers every machine it is given, and each row says which machine it came from`() {
        reported(web, "nginx" to "1.29")
        reported(db, "postgresql" to "18.1")

        val page = service.packages(listOf(web, db))

        page.entries.map { it.sbomPackage.name to it.server.name.name } shouldContainExactly
            listOf("nginx" to "web-1", "postgresql" to "db-1")
    }

    /** A machine that never reported is not an error; it simply has no packages. */
    @Test
    fun `leaves out a machine that never reported`() {
        reported(web, "bash" to "5.2")
        `when`(repository.latest(db.id)).thenReturn(null)

        val page = service.packages(listOf(web, db))

        page.total shouldBe 1
        page.entries
            .single()
            .server.name.name shouldBe "web-1"
    }

    /**
     * A stored document that no longer parses is a fault of this controller, not of the request,
     * so the machine it belongs to drops out and every other machine is still answered.
     */
    @Test
    fun `leaves out a machine whose stored report does not parse`() {
        `when`(repository.latest(web.id)).thenReturn(
            ServerSyftReportEntity(UUID.randomUUID(), web.id, SyftReportType.CYCLONEDX, "{\"nope\": true}", NOW, NOW),
        )
        reported(db, "postgresql" to "18.1")

        val page = service.packages(listOf(web, db))

        page.total shouldBe 1
        page.entries
            .single()
            .sbomPackage.name shouldBe "postgresql"
    }

    @Test
    fun `search keeps the packages whose name contains it, whatever the case`() {
        reported(web, "openssl" to "3.5", "libssl3" to "3.5", "bash" to "5.2")

        service.packages(listOf(web), search = "SSL").entries.map { it.sbomPackage.name } shouldContainExactly
            listOf("libssl3", "openssl")
    }

    @Test
    fun `search also matches the version and the package url`() {
        reported(web, "bash" to "5.2.37", "jq" to "1.8.1")

        service.packages(listOf(web), search = "5.2.37").entries.map { it.sbomPackage.name } shouldContainExactly
            listOf("bash")
        service.packages(listOf(web), search = "pkg:deb/debian/jq").entries.map { it.sbomPackage.name } shouldContainExactly
            listOf("jq")
    }

    /** Blank is not a search: a reader who cleared the box gets everything back. */
    @Test
    fun `a blank search keeps everything`() {
        reported(web, "bash" to "5.2", "jq" to "1.8")

        service.packages(listOf(web), search = "   ").total shouldBe 2
    }

    @Test
    fun `a page holds 25 entries and no caller can ask for more`() {
        reported(web, *(1..60).map { "pkg-%02d".format(it) to "1.0" }.toTypedArray())

        val first = service.packages(listOf(web), pageSize = 500)

        first.pageSize shouldBe ServerSbomService.MAX_PAGE_SIZE
        first.entries.size shouldBe 25
        first.total shouldBe 60
        first.entries
            .first()
            .sbomPackage.name shouldBe "pkg-01"

        val third = service.packages(listOf(web), page = 2)
        third.entries.size shouldBe 10
        third.entries
            .first()
            .sbomPackage.name shouldBe "pkg-51"
    }

    /** The total counts what matches, not what the whole machine holds. */
    @Test
    fun `the total counts the matches and not the window`() {
        reported(web, *(1..40).map { "pkg-%02d".format(it) to "1.0" }.toTypedArray())

        // 40 match, and the window still holds a page of them
        val all = service.packages(listOf(web), search = "pkg-")
        all.total shouldBe 40
        all.entries.size shouldBe 25

        // pkg-10 to pkg-19
        val narrowed = service.packages(listOf(web), search = "pkg-1")
        narrowed.total shouldBe 10
        narrowed.entries.size shouldBe 10
    }

    /** A search that narrowed the list under the open page is told there is nothing, not refused. */
    @Test
    fun `a page past the end is empty`() {
        reported(web, "bash" to "5.2")

        val page = service.packages(listOf(web), page = 7)

        page.entries.shouldContainExactly(emptyList())
        page.total shouldBe 1
        page.page shouldBe 7
    }

    @Test
    fun `answers an empty page for no machines at all`() {
        val page = service.packages(emptyList())

        page.total shouldBe 0
        page.entries.shouldContainExactly(emptyList())
    }

    private fun reported(
        server: BaseServerEntity,
        vararg packages: Pair<String, String>,
    ) {
        `when`(repository.latest(server.id)).thenReturn(report(NOW, *packages))
    }

    private fun report(
        reportCreated: Instant,
        vararg packages: Pair<String, String>,
    ) = ServerSyftReportEntity(
        id = UUID.randomUUID(),
        server = ServerId(UUID.randomUUID()),
        type = SyftReportType.CYCLONEDX,
        report = cycloneDx(reportCreated, *packages),
        reportCreated = reportCreated,
        created = reportCreated,
    )

    private fun cycloneDx(
        timestamp: Instant,
        vararg packages: Pair<String, String>,
    ): String {
        val components =
            packages.joinToString(",") { (name, version) ->
                """
                {
                  "type": "library",
                  "name": "$name",
                  "version": "$version",
                  "purl": "pkg:deb/debian/$name@$version"
                }
                """.trimIndent()
            }

        return """
            {
              "bomFormat": "CycloneDX",
              "specVersion": "1.7",
              "version": 1,
              "metadata": {"timestamp": "$timestamp"},
              "components": [$components]
            }
            """.trimIndent()
    }

    private fun server(name: String) =
        ServerEntity(
            id = ServerId(UUID.randomUUID()),
            resourceId = ServerResourceId(name),
            name = ServerName(name),
            serverType = ServerTypeEntityReference(ServerTypeId(UUID.randomUUID()), ServerTypeName("cx22")),
            ipAddressV4 = null,
            ipAddressV6 = null,
        )

    companion object {
        private val NOW: Instant = Instant.parse("2026-09-05T10:15:30Z")
    }
}
