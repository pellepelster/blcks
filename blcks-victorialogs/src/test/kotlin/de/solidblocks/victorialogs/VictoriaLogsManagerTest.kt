package de.solidblocks.victorialogs

import com.sun.net.httpserver.HttpServer
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.time.Duration
import java.time.Instant

class VictoriaLogsManagerTest {
    private lateinit var server: HttpServer
    private lateinit var manager: VictoriaLogsManager

    private var lastMethod: String? = null
    private var lastPath: String? = null
    private var lastContentType: String? = null
    private var lastAuthorization: String? = null
    private var lastAccountId: String? = null
    private var lastProjectId: String? = null
    private var lastBody: String? = null

    private var responseStatus = 200
    private var responseBody = SUCCESS_BODY

    @BeforeEach
    fun startServer() {
        server = HttpServer.create(InetSocketAddress(0), 0)
        server.createContext("/") { exchange ->
            lastMethod = exchange.requestMethod
            lastPath = exchange.requestURI.path
            lastContentType = exchange.requestHeaders.getFirst("Content-Type")
            lastAuthorization = exchange.requestHeaders.getFirst("Authorization")
            lastAccountId = exchange.requestHeaders.getFirst("AccountID")
            lastProjectId = exchange.requestHeaders.getFirst("ProjectID")
            lastBody = exchange.requestBody.readBytes().toString(Charsets.UTF_8)

            val bytes = responseBody.toByteArray()
            exchange.sendResponseHeaders(responseStatus, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        manager = VictoriaLogsManager("http://localhost:${server.address.port}", "controller", "s3cret")
    }

    @AfterEach
    fun stopServer() {
        server.stop(0)
    }

    private fun query() =
        manager.statsQueryRange(
            query = "_stream:{service_resource_id=\"abc\"} | stats by (status) count() requests",
            start = Instant.ofEpochSecond(1704067200),
            end = Instant.ofEpochSecond(1704153600),
            step = Duration.ofHours(1),
            tenant = LogsTenant(42, 7),
        )

    private fun formField(name: String) =
        lastBody
            .shouldNotBeNull()
            .split("&")
            .map { it.split("=", limit = 2) }
            .first { it[0] == name }[1]
            .let { URLDecoder.decode(it, Charsets.UTF_8) }

    @Test
    fun `statsQueryRange names the tenant the store should answer for`() {
        query()

        lastAccountId shouldBe "42"
        lastProjectId shouldBe "7"
    }

    @Test
    fun `statsQueryRange posts the query form encoded to the stats endpoint`() {
        query()

        lastMethod shouldBe "POST"
        lastPath shouldBe "/select/logsql/stats_query_range"
        lastContentType shouldBe "application/x-www-form-urlencoded"
        formField("query") shouldBe "_stream:{service_resource_id=\"abc\"} | stats by (status) count() requests"
        formField("start") shouldBe "1704067200"
        formField("end") shouldBe "1704153600"
        formField("step") shouldBe "3600s"
    }

    @Test
    fun `statsQueryRange authenticates preemptively so no challenge round trip is needed`() {
        query()

        // base64("controller:s3cret")
        lastAuthorization shouldBe "Basic Y29udHJvbGxlcjpzM2NyZXQ="
    }

    @Test
    fun `statsQueryRange parses a matrix result into labelled series`() {
        val series = query()

        series shouldHaveSize 1
        // the aggregation name is carried separately: it is not part of the grouping
        series[0].name shouldBe "requests"
        series[0].labels shouldBe mapOf("status" to "200")
        series[0].points shouldHaveSize 2
        series[0].points[0].timestamp shouldBe Instant.ofEpochSecond(1704067200)
        series[0].points[0].value shouldBe 12.0
        series[0].points[1].value shouldBe 7.0
    }

    @Test
    fun `statsQueryRange keeps the aggregations of a multi function stats pipe apart`() {
        responseBody =
            """
            {"status":"success","data":{"resultType":"matrix","result":[
              {"metric":{"__name__":"requests","status":"200"},"values":[[1704067200,"12"]]},
              {"metric":{"__name__":"bytes","status":"200"},"values":[[1704067200,"20480"]]}
            ]}}
            """.trimIndent()

        val series = query()

        series.map { it.name } shouldBe listOf("requests", "bytes")
        // both series group on the same labels; only the name separates them
        series.map { it.labels } shouldBe listOf(mapOf("status" to "200"), mapOf("status" to "200"))
        series[1].points[0].value shouldBe 20480.0
    }

    @Test
    fun `statsQueryRange returns no series when nothing matched`() {
        responseBody = """{"status":"success","data":{"resultType":"matrix","result":[]}}"""

        query() shouldHaveSize 0
    }

    @Test
    fun `statsQueryRange raises an exception when the request is rejected`() {
        responseStatus = 400
        responseBody = "cannot parse query"

        val exception = shouldThrow<VictoriaLogsException> { query() }

        exception.status shouldBe 400
        exception.message.shouldNotBeNull() shouldContain "cannot parse query"
    }

    @Test
    fun `statsQueryRange raises an exception for an error carried by a 200 response`() {
        // victorialogs answers a rejected query with 200 and status=error, so a check on
        // the http status alone would hand the caller an empty result instead of a failure
        responseBody = """{"status":"error","error":"missing stats pipe"}"""

        val exception = shouldThrow<VictoriaLogsException> { query() }

        exception.message.shouldNotBeNull() shouldContain "missing stats pipe"
    }

    companion object {
        private val SUCCESS_BODY =
            """
            {"status":"success","data":{"resultType":"matrix","result":[
              {"metric":{"__name__":"requests","status":"200"},
               "values":[[1704067200,"12"],[1704070800,"7"]]}
            ]}}
            """.trimIndent()
    }
}
