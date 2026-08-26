package de.solidblocks.cloud.backend.deployment

import com.sun.net.httpserver.HttpServer
import de.solidblocks.base.entities.DeploymentId
import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.EnvironmentName
import de.solidblocks.base.entities.EnvironmentResourceId
import de.solidblocks.base.entities.LogsAccountId
import de.solidblocks.base.entities.LogsProjectId
import de.solidblocks.base.entities.ResourceGroupId
import de.solidblocks.base.entities.ResourceGroupName
import de.solidblocks.base.entities.ResourceGroupResourceId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.ServiceName
import de.solidblocks.base.entities.ServiceResourceId
import de.solidblocks.base.entities.TenantId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.base.entities.TenantResourceId
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.deployments.DeploymentStatus
import de.solidblocks.cloud.model.detachedHealth
import de.solidblocks.cloud.model.detachedStatus
import de.solidblocks.cloud.model.references.EnvironmentEntityReference
import de.solidblocks.cloud.model.references.ResourceGroupEntityReference
import de.solidblocks.cloud.model.references.ServiceEntityReference
import de.solidblocks.cloud.model.references.TenantEntityReference
import de.solidblocks.victorialogs.VictoriaLogsManager
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.time.Instant
import java.util.UUID

class DeploymentLogsServiceTest {
    private lateinit var server: HttpServer
    private lateinit var service: DeploymentLogsService

    private data class Request(
        val accountId: String?,
        val projectId: String?,
        val form: Map<String, String>,
    )

    // a page asks twice - the lines, then their count - so the requests are told apart by
    // what they ask for rather than by where they go
    private val requests = mutableListOf<Request>()
    private var linesBody = ""
    private var countBody = ""

    @BeforeEach
    fun startServer() {
        server = HttpServer.create(InetSocketAddress(0), 0)
        server.createContext("/") { exchange ->
            val body = exchange.requestBody.readBytes().toString(Charsets.UTF_8)
            val form =
                body
                    .split("&")
                    .map { it.split("=", limit = 2) }
                    .associate { it[0] to URLDecoder.decode(it[1], Charsets.UTF_8) }
            requests += Request(exchange.requestHeaders.getFirst("AccountID"), exchange.requestHeaders.getFirst("ProjectID"), form)
            val bytes = (if ("stats count()" in form.getValue("query")) countBody else linesBody).toByteArray()
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        service = DeploymentLogsService(VictoriaLogsManager("http://localhost:${server.address.port}", "controller", "secret"))
    }

    @AfterEach
    fun stopServer() {
        server.stop(0)
    }

    private fun linesRequest() = requests.first { "stats count()" !in it.form.getValue("query") }

    private fun countRequest() = requests.first { "stats count()" in it.form.getValue("query") }

    @Test
    fun `a page reads the deployment's stream newest first, by offset and limit`() {
        service.page(deployment(), page = 2, pageSize = 50, search = null, until = null, now = NOW)

        val request = linesRequest()
        request.form["query"] shouldBe "$FILTER | sort by (_time) desc"
        request.form["limit"] shouldBe "50"
        request.form["offset"] shouldBe "100"
        // the window ends now and reaches back a week
        request.form["end"] shouldBe NOW.epochSecond.toString()
        request.form["start"] shouldBe NOW.minus(DeploymentLogsService.WINDOW).epochSecond.toString()
    }

    @Test
    fun `a page counts the whole window with a stats pipe`() {
        countBody = """{"n":"137"}"""

        val page = service.page(deployment(), page = 0, pageSize = 50, search = null, until = null, now = NOW)

        page.total shouldBe 137
        val request = countRequest()
        request.form["query"] shouldBe "$FILTER | stats count() as n"
        request.form["limit"] shouldBe null
        request.form["offset"] shouldBe null
        request.form["end"] shouldBe NOW.epochSecond.toString()
    }

    @Test
    fun `a page ends at the moment it was handed, so the following pages stay put`() {
        val until = Instant.parse("2026-08-24T12:00:00Z")

        val page = service.page(deployment(), page = 1, pageSize = 50, search = null, until = until, now = NOW)

        page.windowEnd shouldBe until
        page.windowStart shouldBe until.minus(DeploymentLogsService.WINDOW)
        linesRequest().form["end"] shouldBe until.epochSecond.toString()
    }

    @Test
    fun `a search is a case insensitive phrase on the message`() {
        service.page(deployment(), page = 0, pageSize = 50, search = "Started Application", until = null, now = NOW)

        linesRequest().form["query"] shouldBe "$FILTER _msg:i(\"Started Application\") | sort by (_time) desc"
        countRequest().form["query"] shouldBe "$FILTER _msg:i(\"Started Application\") | stats count() as n"
    }

    // the one part of a query that is typed by a person: nothing in it may end the phrase
    @Test
    fun `a search cannot escape its phrase`() {
        service.page(deployment(), page = 0, pageSize = 50, search = "a\"b\\c", until = null, now = NOW)

        linesRequest().form["query"] shouldBe "$FILTER _msg:i(\"a\\\"b\\\\c\") | sort by (_time) desc"
    }

    @Test
    fun `since reads what came after a point in time`() {
        val since = Instant.parse("2026-08-25T09:29:30Z")
        linesBody = """{"_time":"2026-08-25T09:29:45Z","_msg":"later","unit":"svc.service","priority":"6"}"""

        val page = service.since(deployment(), since, limit = 100, search = null, now = NOW)

        val request = requests.single()
        request.form["query"] shouldBe "$FILTER _time:($since, $NOW] | sort by (_time) desc"
        request.form["limit"] shouldBe "100"
        page.lines shouldHaveSize 1
        page.total shouldBe 1
        page.windowStart shouldBe since
    }

    @Test
    fun `lines carry the record's time, message, priority, unit and server`() {
        linesBody =
            """
            {"_time":"2026-08-25T09:29:45Z","_msg":"Started","unit":"svc.service","priority":"6","server_resource_id":"srv000000001","host":"h"}
            {"_time":"2026-08-25T09:29:40Z","_msg":"Booting"}
            """.trimIndent()

        val lines = service.page(deployment(), page = 0, pageSize = 50, search = null, until = null, now = NOW).lines

        lines shouldHaveSize 2
        with(lines[0]) {
            time shouldBe Instant.parse("2026-08-25T09:29:45Z")
            message shouldBe "Started"
            priority shouldBe 6
            unit shouldBe "svc.service"
            server shouldBe "srv000000001"
        }
        lines[1].priority shouldBe null
        lines[1].unit shouldBe null
    }

    // the machine's records are filed under its tenant and environment at the store, the pair
    // its write token names - never under the root tenant the platform's own writers use
    @Test
    fun `the query names the tenant and environment the machine writes into`() {
        service.page(deployment(), page = 0, pageSize = 50, search = null, until = null, now = NOW)

        requests.forEach {
            it.accountId shouldBe "42"
            it.projectId shouldBe "7"
        }
    }

    @Test
    fun `a resource id that is not a plain identifier is refused`() {
        shouldThrow<IllegalArgumentException> {
            service.page(
                deployment(deploymentResourceId = DeploymentResourceId("a\" or true")),
                page = 0,
                pageSize = 50,
                search = null,
                until = null,
                now = NOW,
            )
        }
    }

    @Test
    fun `a page out of range is refused`() {
        shouldThrow<IllegalArgumentException> {
            service.page(
                deployment(),
                page = -1,
                pageSize = 50,
                search = null,
                until = null,
                now = NOW,
            )
        }
        shouldThrow<IllegalArgumentException> { service.page(deployment(), page = 0, pageSize = 0, search = null, until = null, now = NOW) }
    }

    private fun deployment(deploymentResourceId: DeploymentResourceId = DeploymentResourceId("dep000000001")): DeploymentEntity {
        val tenant =
            TenantEntityReference(TenantId(UUID.randomUUID()), TenantResourceId("tenant000001"), TenantName("acme"), LogsAccountId(42))
        val resourceGroup =
            ResourceGroupEntityReference(
                ResourceGroupId(UUID.randomUUID()),
                ResourceGroupResourceId("group0000001"),
                ResourceGroupName("default"),
                tenant,
            )
        return DeploymentEntity(
            id = DeploymentId(UUID.randomUUID()),
            resourceId = deploymentResourceId,
            service =
                ServiceEntityReference(
                    ServiceId(UUID.randomUUID()),
                    ServiceResourceId("service00001"),
                    ServiceName("app"),
                    "java-spring",
                    0,
                    resourceGroup,
                ),
            server = null,
            version = 1,
            supersededBy = null,
            environment =
                EnvironmentEntityReference(
                    EnvironmentId(UUID.randomUUID()),
                    EnvironmentResourceId("env000000001"),
                    EnvironmentName("default"),
                    tenant,
                    LogsProjectId(7),
                ),
            created = NOW,
            health = detachedHealth(timestamp = NOW),
            status = detachedStatus(DeploymentStatus.ok, timestamp = NOW),
        )
    }

    companion object {
        private val NOW = Instant.parse("2026-08-25T09:30:00Z")

        private const val FILTER =
            "_stream:{tenant_resource_id=\"tenant000001\",environment_resource_id=\"env000000001\"," +
                "service_resource_id=\"service00001\",scope=\"service\"} deployment_resource_id:\"dep000000001\""
    }
}
