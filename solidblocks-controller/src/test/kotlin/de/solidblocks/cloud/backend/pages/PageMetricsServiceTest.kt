package de.solidblocks.cloud.backend.pages

import com.sun.net.httpserver.HttpServer
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.backend.metrics.MetricsRange
import de.solidblocks.cloud.model.entities.HealthId
import de.solidblocks.cloud.model.entities.ResourceGroupId
import de.solidblocks.cloud.model.entities.ResourceGroupName
import de.solidblocks.cloud.model.entities.ResourceGroupResourceId
import de.solidblocks.cloud.model.entities.ServiceId
import de.solidblocks.cloud.model.entities.ServiceName
import de.solidblocks.cloud.model.entities.ServiceResourceId
import de.solidblocks.cloud.model.entities.StatusId
import de.solidblocks.cloud.model.entities.TenantId
import de.solidblocks.cloud.model.entities.TenantName
import de.solidblocks.cloud.model.entities.TenantResourceId
import de.solidblocks.cloud.model.resourcegroups.ResourceGroupEntityReference
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.cloud.model.status.EntityStatus
import de.solidblocks.cloud.model.status.HealthEntity
import de.solidblocks.cloud.model.status.StatusEntity
import de.solidblocks.cloud.model.tenants.TenantEntityReference
import de.solidblocks.victorialogs.VictoriaLogsManager
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.time.Instant
import java.util.UUID

class PageMetricsServiceTest {
    private lateinit var server: HttpServer
    private lateinit var service: PageMetricsService

    private var lastBody: String? = null
    private var responseBody = emptyResult()

    @BeforeEach
    fun startServer() {
        server = HttpServer.create(InetSocketAddress(0), 0)
        server.createContext("/") { exchange ->
            lastBody = exchange.requestBody.readBytes().toString(Charsets.UTF_8)
            val bytes = responseBody.toByteArray()
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        service =
            PageMetricsService(
                VictoriaLogsManager("http://localhost:${server.address.port}", "controller", "secret"),
            )
    }

    @AfterEach
    fun stopServer() {
        server.stop(0)
    }

    private fun formField(name: String) =
        lastBody
            .shouldNotBeNull()
            .split("&")
            .map { it.split("=", limit = 2) }
            .first { it[0] == name }[1]
            .let { URLDecoder.decode(it, Charsets.UTF_8) }

    @Test
    fun `metrics queries the page's own stream and groups by status`() {
        service.metrics(page(), MetricsRange.LAST_24_HOURS, NOW)

        formField("query") shouldBe
            "_stream:{tenant_resource_id=\"tenant000001\",service_resource_id=\"service00001\"} " +
            "| stats by (status) count() requests, sum(size) bytes"
    }

    @Test
    fun `metrics buckets the last 24 hours hourly with an exclusive end`() {
        val metrics = service.metrics(page(), MetricsRange.LAST_24_HOURS, NOW)

        // 09:30 falls in the 09:00 bucket, which is the last one; 23 hourly buckets precede it
        metrics.start shouldBe Instant.parse("2026-08-10T10:00:00Z")
        metrics.end shouldBe Instant.parse("2026-08-11T10:00:00Z")
        metrics.bucketStarts shouldHaveSize 24
        metrics.bucketStarts.last() shouldBe Instant.parse("2026-08-11T09:00:00Z")
        formField("step") shouldBe "3600s"
    }

    @Test
    fun `metrics widens the bucket rather than the column count for longer ranges`() {
        service.metrics(page(), MetricsRange.LAST_7_DAYS, NOW).bucketStarts shouldHaveSize 28
        formField("step") shouldBe "21600s"

        service.metrics(page(), MetricsRange.LAST_30_DAYS, NOW).bucketStarts shouldHaveSize 30
        formField("step") shouldBe "86400s"
    }

    @Test
    fun `metrics fills the buckets the log store omitted with zeros`() {
        // only two of the 24 hourly buckets carry records
        responseBody = result("200" to listOf(BUCKET_A to 5, BUCKET_B to 3))

        val metrics = service.metrics(page(), MetricsRange.LAST_24_HOURS, NOW)

        val success = metrics.classSeries.single { it.statusClass == StatusClass.SUCCESS }
        success.values shouldHaveSize 24
        success.total shouldBe 8
        success.values.count { it > 0 } shouldBe 2
    }

    @Test
    fun `metrics folds exact status codes into their response class`() {
        responseBody =
            result(
                "200" to listOf(BUCKET_A to 10),
                "204" to listOf(BUCKET_A to 2),
                "301" to listOf(BUCKET_A to 4),
                "404" to listOf(BUCKET_A to 3),
                "502" to listOf(BUCKET_A to 1),
            )

        val metrics = service.metrics(page(), MetricsRange.LAST_24_HOURS, NOW)
        val totals = metrics.classSeries.associate { it.statusClass to it.total }

        totals[StatusClass.SUCCESS] shouldBe 12
        totals[StatusClass.REDIRECT] shouldBe 4
        totals[StatusClass.CLIENT_ERROR] shouldBe 3
        totals[StatusClass.SERVER_ERROR] shouldBe 1
        // the exact codes survive for the tooltip
        metrics.statusCodeSeries.map { it.status } shouldBe listOf("200", "204", "301", "404", "502")
    }

    @Test
    fun `metrics drops status values outside the four classes`() {
        responseBody =
            result(
                "200" to listOf(BUCKET_A to 10),
                "101" to listOf(BUCKET_A to 7),
                "abc" to listOf(BUCKET_A to 9),
            )

        val metrics = service.metrics(page(), MetricsRange.LAST_24_HOURS, NOW)

        metrics.totalRequests shouldBe 10
        metrics.statusCodeSeries.map { it.status } shouldBe listOf("200")
    }

    @Test
    fun `metrics counts 4xx and 5xx as errors`() {
        responseBody =
            result(
                "200" to listOf(BUCKET_A to 96),
                "404" to listOf(BUCKET_A to 3),
                "500" to listOf(BUCKET_A to 1),
            )

        val metrics = service.metrics(page(), MetricsRange.LAST_24_HOURS, NOW)

        metrics.totalRequests shouldBe 100
        metrics.errorRequests shouldBe 4
        metrics.errorRate shouldBe 0.04
    }

    @Test
    fun `metrics reports an empty window rather than a gap when nothing was served`() {
        val metrics = service.metrics(page(), MetricsRange.LAST_24_HOURS, NOW)

        // all four classes are present so nothing downstream has to invent a series
        metrics.classSeries shouldHaveSize 4
        metrics.classSeries.forEach { it.values shouldBe List(24) { 0L } }
        metrics.statusCodeSeries.shouldBeEmpty()
        metrics.totalRequests shouldBe 0
        metrics.errorRate shouldBe 0.0
    }

    @Test
    fun `metrics sums the served bytes across all status codes per bucket`() {
        responseBody =
            withBytes(
                arrayOf("200" to listOf(BUCKET_A to 2), "404" to listOf(BUCKET_A to 1)),
                arrayOf("200" to listOf(BUCKET_A to 2048), "404" to listOf(BUCKET_A to 512)),
            )

        val metrics = service.metrics(page(), MetricsRange.LAST_24_HOURS, NOW)

        metrics.bytesValues shouldHaveSize 24
        // one column carries the sum over both codes, the rest are zero-filled
        metrics.bytesValues.filter { it > 0 } shouldBe listOf(2560L)
        metrics.totalBytes shouldBe 2560
    }

    @Test
    fun `metrics keeps the bytes on the same grid as the requests`() {
        responseBody =
            withBytes(
                arrayOf("200" to listOf(BUCKET_A to 5)),
                arrayOf("200" to listOf(BUCKET_B to 900)),
            )

        val metrics = service.metrics(page(), MetricsRange.LAST_24_HOURS, NOW)
        val requests = metrics.classSeries.single { it.statusClass == StatusClass.SUCCESS }.values

        // the window starts at 10:00Z, so BUCKET_A (14:00Z) is column 4 and BUCKET_B
        // (09:00Z next day) is the last one; the two aggregations do not shift each other
        requests.indexOfFirst { it > 0 } shouldBe 4
        metrics.bytesValues.indexOfFirst { it > 0 } shouldBe 23
        metrics.totalBytes shouldBe 900
    }

    @Test
    fun `metrics excludes bytes served under a status outside the four classes`() {
        responseBody =
            withBytes(
                arrayOf("200" to listOf(BUCKET_A to 1)),
                arrayOf("200" to listOf(BUCKET_A to 100), "abc" to listOf(BUCKET_A to 9999)),
            )

        val metrics = service.metrics(page(), MetricsRange.LAST_24_HOURS, NOW)

        // the same guard as the request counts, so the two totals describe one set of records
        metrics.totalBytes shouldBe 100
    }

    @Test
    fun `metrics reports zero bytes when nothing was served`() {
        val metrics = service.metrics(page(), MetricsRange.LAST_24_HOURS, NOW)

        metrics.bytesValues shouldBe List(24) { 0L }
        metrics.totalBytes shouldBe 0
    }

    @Test
    fun `metrics rejects a resource id that is not a plain identifier`() {
        shouldThrow<IllegalArgumentException> {
            service.metrics(page(serviceResourceId = "a\" or true"), MetricsRange.LAST_24_HOURS, NOW)
        }
    }

    private fun page(
        tenantResourceId: String = "tenant000001",
        serviceResourceId: String = "service00001",
    ): ServiceEntity {
        val tenant =
            TenantEntityReference(
                TenantId(UUID.randomUUID()),
                TenantResourceId(tenantResourceId),
                TenantName("tenant1"),
            )
        return ServiceEntity(
            id = ServiceId(UUID.randomUUID()),
            name = ServiceName("blog"),
            resourceId = ServiceResourceId(serviceResourceId),
            health = HealthEntity(HealthId(UUID.randomUUID()), UUID.randomUUID(), HealthStatus.healthy, NOW),
            status = StatusEntity(StatusId(UUID.randomUUID()), UUID.randomUUID(), EntityStatus.ok, NOW),
            type = "pages",
            created = NOW,
            updated = null,
            resourceGroup =
                ResourceGroupEntityReference(
                    ResourceGroupId(UUID.randomUUID()),
                    ResourceGroupResourceId("group0000001"),
                    ResourceGroupName("default"),
                    tenant,
                ),
        )
    }

    companion object {
        private val NOW = Instant.parse("2026-08-11T09:30:00Z")

        // two hourly buckets inside the 24 hour window ending at NOW
        private const val BUCKET_A = "2026-08-10T14:00:00Z"
        private const val BUCKET_B = "2026-08-11T09:00:00Z"

        private fun emptyResult() = """{"status":"success","data":{"resultType":"matrix","result":[]}}"""

        private fun result(vararg series: Pair<String, List<Pair<String, Int>>>) = matrix("requests", *series)

        /** A matrix carrying both aggregations for the same status/points. */
        private fun withBytes(
            requests: Array<out Pair<String, List<Pair<String, Int>>>>,
            bytes: Array<out Pair<String, List<Pair<String, Int>>>>,
        ): String {
            val body = matrix("requests", *requests).removeSuffix("]}}")
            val extra = matrix("bytes", *bytes).substringAfter("\"result\":[")
            return "$body,$extra"
        }

        private fun matrix(
            name: String,
            vararg series: Pair<String, List<Pair<String, Int>>>,
        ): String {
            val results =
                series.joinToString(",") { (status, points) ->
                    val values =
                        points.joinToString(",") { (at, count) ->
                            "[${Instant.parse(at).epochSecond},\"$count\"]"
                        }
                    """{"metric":{"__name__":"$name","status":"$status"},"values":[$values]}"""
                }
            return """{"status":"success","data":{"resultType":"matrix","result":[$results]}}"""
        }
    }
}
