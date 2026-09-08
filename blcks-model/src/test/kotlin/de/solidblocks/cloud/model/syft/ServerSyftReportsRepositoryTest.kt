package de.solidblocks.cloud.model.syft

import com.fasterxml.jackson.databind.ObjectMapper
import de.solidblocks.cloud.model.ModelTestConfiguration
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.servers.EnvironmentServersRepository
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import java.time.Instant

@SpringBootTest(classes = [ModelTestConfiguration::class])
@ExtendWith(ModelTestbedExtension::class)
class ServerSyftReportsRepositoryTest
    @Autowired
    constructor(
        private val repository: ServerSyftReportsRepository,
        private val environmentServersRepository: EnvironmentServersRepository,
    ) {
        private val cycloneDx = """{"bomFormat":"CycloneDX","specVersion":"1.7","version":1}"""
        private val spdx = """{"spdxVersion":"SPDX-2.3","SPDXID":"SPDXRef-DOCUMENT"}"""
        private val scanned: Instant = Instant.parse("2026-09-04T02:00:00Z")

        @Test
        fun `create keeps the document against the reporting server`(modelTestbed: ModelTestbed) {
            val server = server(modelTestbed, "web-1")

            val created = repository.create(server, SyftReportType.CYCLONEDX, cycloneDx, scanned)

            created.server shouldBe server
            created.type shouldBe SyftReportType.CYCLONEDX
            created.report shouldBe cycloneDx
            created.reportCreated shouldBe scanned

            val stored = repository.list(server).single()
            stored.id shouldBe created.id
            // jsonb keeps the value, not the bytes: postgres reorders the keys and drops the
            // whitespace, so the document is compared as json rather than as text
            stored.report.asJson() shouldBe cycloneDx.asJson()
            // the moment of the scan round-trips, and is not the moment the row was written
            stored.reportCreated shouldBe scanned
            stored.created shouldBe created.created
        }

        @Test
        fun `a server reports in both formats, and each is listed on its own`(modelTestbed: ModelTestbed) {
            val server = server(modelTestbed, "web-2")

            repository.create(server, SyftReportType.CYCLONEDX, cycloneDx, scanned)
            repository.create(server, SyftReportType.SPDX, spdx, scanned)

            repository.list(server).map { it.type }.toSet() shouldBe setOf(SyftReportType.CYCLONEDX, SyftReportType.SPDX)
            repository
                .list(server, SyftReportType.SPDX)
                .single()
                .report
                .asJson() shouldBe spdx.asJson()
            repository
                .list(server, SyftReportType.CYCLONEDX)
                .single()
                .report
                .asJson() shouldBe cycloneDx.asJson()
        }

        @Test
        fun `latest is the newest report of that format, and null before the first one`(modelTestbed: ModelTestbed) {
            val server = server(modelTestbed, "web-3")

            repository.latest(server, SyftReportType.SPDX).shouldBeNull()

            // written first, but scanned later: the newest report is the newest scan
            val newer =
                repository.create(server, SyftReportType.SPDX, """{"spdxVersion":"SPDX-2.3","name":"newer"}""", scanned)
            repository.create(server, SyftReportType.SPDX, spdx, scanned.minusSeconds(3600))

            repository.latest(server, SyftReportType.SPDX).shouldNotBeNull().id shouldBe newer.id
            // the other format has none of its own yet
            repository.latest(server, SyftReportType.CYCLONEDX).shouldBeNull()
        }

        /**
         * The format-blind [ServerSyftReportsRepository.latest] is what the package list reads:
         * either format holds the same packages, so what orders the rows is the scan and not the
         * format they were written in.
         */
        @Test
        fun `latest without a format is the newest scan of either format`(modelTestbed: ModelTestbed) {
            val server = server(modelTestbed, "web-6")

            repository.latest(server).shouldBeNull()

            repository.create(server, SyftReportType.CYCLONEDX, cycloneDx, scanned.minusSeconds(3600))
            val newer = repository.create(server, SyftReportType.SPDX, spdx, scanned)

            repository.latest(server).shouldNotBeNull().id shouldBe newer.id

            // a newer scan of the other format wins in turn - the format does not order anything
            val newest =
                repository.create(
                    server,
                    SyftReportType.CYCLONEDX,
                    """{"bomFormat":"CycloneDX","specVersion":"1.7","version":2}""",
                    scanned.plusSeconds(3600),
                )

            repository.latest(server).shouldNotBeNull().id shouldBe newest.id
        }

        /**
         * A scan writes both formats in the same second, so the two rows are only told apart by
         * the format. CycloneDX wins: it says what kind of thing each package is, which syft
         * writes into almost no SPDX package.
         */
        @Test
        fun `latest takes the CycloneDX document of a scan that wrote both`(modelTestbed: ModelTestbed) {
            val server = server(modelTestbed, "web-7")

            // in the order the machine posts them, so the SPDX row is the one stored last
            val cycloneDxReport = repository.create(server, SyftReportType.CYCLONEDX, cycloneDx, scanned)
            repository.create(server, SyftReportType.SPDX, spdx, scanned)

            repository.latest(server).shouldNotBeNull().id shouldBe cycloneDxReport.id
        }

        @Test
        fun `the reports of one server are not the reports of another`(modelTestbed: ModelTestbed) {
            val reporting = server(modelTestbed, "web-4")
            val other = server(modelTestbed, "web-5")

            repository.create(reporting, SyftReportType.CYCLONEDX, cycloneDx, scanned)

            repository.list(other).shouldBeEmpty()
        }

        private fun String.asJson() = ObjectMapper().readTree(this)

        private fun server(
            modelTestbed: ModelTestbed,
            name: String,
        ) = environmentServersRepository
            .create(
                modelTestbed.serverTypeFixture().serverType.id,
                name = name,
                modelTestbed.tenantFixture().environment.id,
                adminPermissions(),
            ).id
    }
