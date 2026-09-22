package de.solidblocks.cloud.controller.services.pages

import com.sun.net.httpserver.HttpServer
import de.solidblocks.base.entities.EnvironmentResourceId
import de.solidblocks.base.entities.LogsAccountId
import de.solidblocks.base.entities.ResourceGroupId
import de.solidblocks.base.entities.ResourceGroupName
import de.solidblocks.base.entities.ResourceGroupResourceId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.ServiceName
import de.solidblocks.base.entities.ServiceResourceId
import de.solidblocks.base.entities.TenantId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.base.entities.TenantResourceId
import de.solidblocks.cloud.backend.metrics.MetricsRange
import de.solidblocks.cloud.backend.metrics.UserAgentGroup
import de.solidblocks.cloud.controller.services.pages.model.StatusClass
import de.solidblocks.cloud.model.detachedHealth
import de.solidblocks.cloud.model.detachedStatus
import de.solidblocks.cloud.model.references.ResourceGroupEntityReference
import de.solidblocks.cloud.model.references.TenantEntityReference
import de.solidblocks.cloud.model.services.ServiceEntity
import de.solidblocks.cloud.model.services.ServiceStatus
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

    // metrics asks the same endpoint twice - once grouped by status for the charts, once
    // by user agent for the clients - so the requests are told apart by what they ask
    // for rather than by where they go
    private val requestBodies = mutableListOf<String>()
    private var responseBody = emptyResult()
    private var userAgentResponseBody = emptyResult()

    @BeforeEach
    fun startServer() {
        server = HttpServer.create(InetSocketAddress(0), 0)
        server.createContext("/") { exchange ->
            val body = exchange.requestBody.readBytes().toString(Charsets.UTF_8)
            requestBodies += body
            val bytes = (if (USER_AGENT_QUERY in body) userAgentResponseBody else responseBody).toByteArray()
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

    private fun formField(
        name: String,
        asking: String = STATUS_QUERY,
    ) = requestBodies
        // the most recent match: a test that calls metrics twice asserts on the last
        .lastOrNull { asking in it }
        .shouldNotBeNull()
        .split("&")
        .map { it.split("=", limit = 2) }
        .first { it[0] == name }[1]
        .let { URLDecoder.decode(it, Charsets.UTF_8) }

    @Test
    fun `metrics queries the page's own stream and groups by status`() {
        service.metrics(page(), MetricsRange.LAST_24_HOURS, now = NOW)

        formField("query") shouldBe
            "_stream:{tenant_resource_id=\"tenant000001\",service_resource_id=\"service00001\"} " +
            "| stats by (status) count() requests, sum(size) bytes"
    }

    @Test
    fun `metrics of one environment asks for that environment's stream`() {
        service.metrics(page(), MetricsRange.LAST_24_HOURS, EnvironmentResourceId("environmen1"), NOW)

        formField("query") shouldBe
            "_stream:{tenant_resource_id=\"tenant000001\",service_resource_id=\"service00001\"," +
            "environment_resource_id=\"environmen1\"} " +
            "| stats by (status) count() requests, sum(size) bytes"
    }

    /** The clients are a second query, and it reads the same records as the charts. */
    @Test
    fun `the client query is narrowed to the same environment`() {
        service.metrics(page(), MetricsRange.LAST_24_HOURS, EnvironmentResourceId("environmen1"), NOW)

        formField("query", asking = USER_AGENT_QUERY) shouldBe
            "_stream:{tenant_resource_id=\"tenant000001\",service_resource_id=\"service00001\"," +
            "environment_resource_id=\"environmen1\"} " +
            "| stats by (user_agent) count() requests"
    }

    @Test
    fun `metrics buckets the last 24 hours hourly with an exclusive end`() {
        val metrics = service.metrics(page(), MetricsRange.LAST_24_HOURS, now = NOW)

        // 09:30 falls in the 09:00 bucket, which is the last one; 23 hourly buckets precede it
        metrics.start shouldBe Instant.parse("2026-08-10T10:00:00Z")
        metrics.end shouldBe Instant.parse("2026-08-11T10:00:00Z")
        metrics.bucketStarts shouldHaveSize 24
        metrics.bucketStarts.last() shouldBe Instant.parse("2026-08-11T09:00:00Z")
        formField("step") shouldBe "3600s"
    }

    @Test
    fun `metrics widens the bucket rather than the column count for longer ranges`() {
        service.metrics(page(), MetricsRange.LAST_7_DAYS, now = NOW).bucketStarts shouldHaveSize 28
        formField("step") shouldBe "21600s"

        service.metrics(page(), MetricsRange.LAST_30_DAYS, now = NOW).bucketStarts shouldHaveSize 30
        formField("step") shouldBe "86400s"
    }

    @Test
    fun `metrics fills the buckets the log store omitted with zeros`() {
        // only two of the 24 hourly buckets carry records
        responseBody = result("200" to listOf(BUCKET_A to 5, BUCKET_B to 3))

        val metrics = service.metrics(page(), MetricsRange.LAST_24_HOURS, now = NOW)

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

        val metrics = service.metrics(page(), MetricsRange.LAST_24_HOURS, now = NOW)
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

        val metrics = service.metrics(page(), MetricsRange.LAST_24_HOURS, now = NOW)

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

        val metrics = service.metrics(page(), MetricsRange.LAST_24_HOURS, now = NOW)

        metrics.totalRequests shouldBe 100
        metrics.errorRequests shouldBe 4
        metrics.errorRate shouldBe 0.04
    }

    @Test
    fun `metrics reports an empty window rather than a gap when nothing was served`() {
        val metrics = service.metrics(page(), MetricsRange.LAST_24_HOURS, now = NOW)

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

        val metrics = service.metrics(page(), MetricsRange.LAST_24_HOURS, now = NOW)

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

        val metrics = service.metrics(page(), MetricsRange.LAST_24_HOURS, now = NOW)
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

        val metrics = service.metrics(page(), MetricsRange.LAST_24_HOURS, now = NOW)

        // the same guard as the request counts, so the two totals describe one set of records
        metrics.totalBytes shouldBe 100
    }

    @Test
    fun `metrics reports zero bytes when nothing was served`() {
        val metrics = service.metrics(page(), MetricsRange.LAST_24_HOURS, now = NOW)

        metrics.bytesValues shouldBe List(24) { 0L }
        metrics.totalBytes shouldBe 0
    }

    @Test
    fun `metrics asks the same stream and grid for the agents that asked`() {
        val metrics = service.metrics(page(), MetricsRange.LAST_24_HOURS, now = NOW)

        formField("query", USER_AGENT_QUERY) shouldBe
            "_stream:{tenant_resource_id=\"tenant000001\",service_resource_id=\"service00001\"} " +
            "| stats by (user_agent) count() requests"
        // the same window and buckets as the charts, so the two can be read together
        formField("start", USER_AGENT_QUERY) shouldBe metrics.start.epochSecond.toString()
        formField("end", USER_AGENT_QUERY) shouldBe metrics.end.epochSecond.toString()
        formField("step", USER_AGENT_QUERY) shouldBe "3600s"
    }

    @Test
    fun `metrics sums the agents of one vendor into a single group, largest first`() {
        userAgentResponseBody =
            agents(
                "Claude-User (claude-code/2.1.227; +https://support.anthropic.com/)" to listOf(BUCKET_A to 30),
                "Claude-User (claude-code/2.1.228; +https://support.anthropic.com/)" to listOf(BUCKET_B to 12),
                "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 " +
                    "(KHTML, like Gecko) Chrome/145.0.0.0 Safari/537.36" to listOf(BUCKET_A to 50),
                "curl/8.7.1" to listOf(BUCKET_A to 5),
            )

        val agents = service.metrics(page(), MetricsRange.LAST_24_HOURS, now = NOW).userAgents

        agents.map { it.group to it.requests } shouldBe
            listOf(
                UserAgentGroup.CHROME to 50L,
                // both claude-code releases, counted once and across two buckets
                UserAgentGroup.ANTHROPIC to 42L,
                UserAgentGroup.SDK to 5L,
            )
    }

    @Test
    fun `metrics keeps the agents on the same grid as the requests`() {
        userAgentResponseBody =
            agents(
                "curl/8.7.1" to listOf(BUCKET_A to 4, BUCKET_B to 6),
            )

        val sdk = service.metrics(page(), MetricsRange.LAST_24_HOURS, now = NOW).userAgents.single()

        sdk.values shouldHaveSize 24
        // BUCKET_A is column 4 and BUCKET_B the last, the same columns the charts use
        sdk.values[4] shouldBe 4L
        sdk.values[23] shouldBe 6L
        sdk.requests shouldBe 10L
    }

    @Test
    fun `metrics counts records without a user agent rather than dropping them`() {
        // records shipped before the agent was logged carry no field at all
        userAgentResponseBody =
            agents(
                "" to listOf(BUCKET_A to 7),
                "curl/8.7.1" to listOf(BUCKET_A to 3),
            )

        val agents = service.metrics(page(), MetricsRange.LAST_24_HOURS, now = NOW).userAgents

        agents.map { it.group to it.requests } shouldBe
            listOf(UserAgentGroup.OTHER to 7L, UserAgentGroup.SDK to 3L)
    }

    @Test
    fun `metrics reports no agents for a window without records`() {
        service.metrics(page(), MetricsRange.LAST_24_HOURS, now = NOW).userAgents.shouldBeEmpty()
    }

    @Test
    fun `metrics rejects a resource id that is not a plain identifier`() {
        shouldThrow<IllegalArgumentException> {
            service.metrics(page(serviceResourceId = ServiceResourceId("a\" or true")), MetricsRange.LAST_24_HOURS, now = NOW)
        }
    }

    private fun page(
        tenantResourceId: TenantResourceId = TenantResourceId("tenant000001"),
        serviceResourceId: ServiceResourceId = ServiceResourceId("service00001"),
    ): ServiceEntity {
        val tenant =
            TenantEntityReference(
                TenantId(UUID.randomUUID()),
                tenantResourceId,
                TenantName("tenant1"),
                LogsAccountId(1),
            )
        return ServiceEntity(
            id = ServiceId(UUID.randomUUID()),
            name = ServiceName("blog"),
            resourceId = serviceResourceId,
            health = detachedHealth(timestamp = NOW),
            status = detachedStatus(ServiceStatus.idle, timestamp = NOW),
            type = "pages",
            version = 0,
            created = NOW,
            updated = null,
            deleted = null,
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

        // url-encoded fragments of the two queries, for telling the requests apart
        private const val STATUS_QUERY = "by+%28status%29"
        private const val USER_AGENT_QUERY = "by+%28user_agent%29"

        /** A matrix of one series per distinct agent, the shape the agents query answers. */
        private fun agents(vararg series: Pair<String, List<Pair<String, Int>>>) = matrix("requests", *series, label = "user_agent")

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
            label: String = "status",
        ): String {
            val results =
                series.joinToString(",") { (value, points) ->
                    val values =
                        points.joinToString(",") { (at, count) ->
                            "[${Instant.parse(at).epochSecond},\"$count\"]"
                        }
                    """{"metric":{"__name__":"$name","$label":${quote(value)}},"values":[$values]}"""
                }
            return """{"status":"success","data":{"resultType":"matrix","result":[$results]}}"""
        }

        private fun quote(value: String) = "\"" + value.replace("\"", "\\\"") + "\""
    }
}
