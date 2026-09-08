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
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.victorialogs.VictoriaLogsManager
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.time.Instant
import java.util.UUID

class DeploymentLogsServiceTest {
    private lateinit var server: HttpServer
    private lateinit var service: DeploymentLogsService
    private lateinit var deploymentService: DeploymentService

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
        deploymentService = mock(DeploymentService::class.java)
        service =
            DeploymentLogsService(
                VictoriaLogsManager("http://localhost:${server.address.port}", "controller", "secret"),
                deploymentService,
            )
    }

    @AfterEach
    fun stopServer() {
        server.stop(0)
    }

    // the elvises only satisfy kotlin's null checks; mockito records the matchers either way
    private fun anyVersionLookup() =
        deploymentService.get(
            any(DeploymentResourceId::class.java) ?: DeploymentResourceId("dep000000000"),
            any(ResourcePermissions::class.java) ?: adminPermissions(),
        )

    /** Answers a version lookup from [known], like the database the cache stands in front of. */
    private fun knownDeployments(vararg known: DeploymentEntity) {
        val byResourceId = known.associateBy { it.resourceId }
        `when`(anyVersionLookup()).thenAnswer { byResourceId[it.getArgument(0)] }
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
    fun `dropping the deployment reads every deployment of the service in the environment`() {
        service.page(deployment(), page = 0, pageSize = 50, search = null, until = null, deploymentOnly = false, now = NOW)

        // the stream key stays: widening reaches the service's other rollouts and nothing else
        linesRequest().form["query"] shouldBe "$STREAM | sort by (_time) desc"
        countRequest().form["query"] shouldBe "$STREAM | stats count() as n"
    }

    @Test
    fun `a widened read still narrows by the search`() {
        service.page(deployment(), page = 0, pageSize = 50, search = "boom", until = null, deploymentOnly = false, now = NOW)

        linesRequest().form["query"] shouldBe "$STREAM _msg:i(\"boom\") | sort by (_time) desc"
    }

    @Test
    fun `since follows the same deployments the page it appends to was read with`() {
        val since = Instant.parse("2026-08-25T09:29:30Z")

        service.since(deployment(), since, limit = 100, search = null, deploymentOnly = false, now = NOW)

        requests.single().form["query"] shouldBe "$STREAM _time:($since, $NOW] | sort by (_time) desc"
    }

    @Test
    fun `a line says which configuration version its deployment rolled out`() {
        val own = deployment(version = 3)
        val other = deployment(DeploymentResourceId("dep000000002"), version = 2)
        knownDeployments(own, other)
        linesBody =
            """{"_time":"2026-08-25T09:29:45Z","_msg":"mine","deployment_resource_id":"dep000000001"}
{"_time":"2026-08-25T09:29:44Z","_msg":"theirs","deployment_resource_id":"dep000000002"}"""

        val page = service.page(own, page = 0, pageSize = 50, search = null, until = null, deploymentOnly = false, now = NOW)

        page.lines.map { it.version } shouldBe listOf(3, 2)
    }

    @Test
    fun `the deployment being read needs no lookup of its own`() {
        val own = deployment(version = 3)
        linesBody = """{"_time":"2026-08-25T09:29:45Z","_msg":"mine","deployment_resource_id":"dep000000001"}"""

        val page = service.page(own, page = 0, pageSize = 50, search = null, until = null, now = NOW)

        page.lines.single().version shouldBe 3
        // the caller already handed the entity over; asking the database for it again is the
        // lookup per line this cache exists to avoid
        verify(deploymentService, never()).let { anyVersionLookup() }
    }

    @Test
    fun `a deployment named by many records is looked up once`() {
        val own = deployment(version = 3)
        knownDeployments(own, deployment(DeploymentResourceId("dep000000002"), version = 2))
        linesBody =
            (1..5).joinToString("\n") {
                """{"_time":"2026-08-25T09:29:4${it}Z","_msg":"line $it","deployment_resource_id":"dep000000002"}"""
            }

        service.page(own, page = 0, pageSize = 50, search = null, until = null, deploymentOnly = false, now = NOW)
        // and a second read finds it already there
        service.page(own, page = 1, pageSize = 50, search = null, until = null, deploymentOnly = false, now = NOW)

        verify(deploymentService).let { anyVersionLookup() }
    }

    @Test
    fun `a record naming a deployment that is gone has no version rather than a wrong one`() {
        val own = deployment(version = 3)
        knownDeployments(own)
        linesBody = """{"_time":"2026-08-25T09:29:45Z","_msg":"orphan","deployment_resource_id":"dep000000009"}"""

        val page = service.page(own, page = 0, pageSize = 50, search = null, until = null, deploymentOnly = false, now = NOW)

        page.lines.single().version shouldBe null
    }

    @Test
    fun `lines carry the record's time, message, level and server`() {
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
            // the priority is not carried, only read: it is the last place a level is looked for
            level shouldBe LogLevel.info
            server shouldBe "srv000000001"
        }
        lines[1].level shouldBe null
        lines[1].server shouldBe null
    }

    @Test
    fun `a level the writer shipped as a field is the line's level`() {
        linesBody =
            """
            {"_time":"2026-08-25T09:29:45Z","_msg":"Started","level":"WARNING","priority":"6"}
            {"_time":"2026-08-25T09:29:44Z","_msg":"Started","log.level":"ERROR","priority":"6"}
            {"_time":"2026-08-25T09:29:43Z","_msg":"Started","severity":"debug","priority":"6"}
            """.trimIndent()

        val lines = service.page(deployment(), page = 0, pageSize = 50, search = null, until = null, now = NOW).lines

        lines.map { it.level } shouldBe listOf(LogLevel.warn, LogLevel.error, LogLevel.debug)
    }

    // a writer logging json leaves its level in the message, flat or nested the way ecs writes it
    @Test
    fun `a level inside a json message is read when no field carries one`() {
        linesBody =
            """
            {"_time":"2026-08-25T09:29:45Z","_msg":"{\"level\":\"warn\",\"message\":\"slow\"}","priority":"6"}
            {"_time":"2026-08-25T09:29:44Z","_msg":"{\"log\":{\"level\":\"error\"},\"message\":\"boom\"}","priority":"6"}
            """.trimIndent()

        val lines = service.page(deployment(), page = 0, pageSize = 50, search = null, until = null, now = NOW).lines

        lines.map { it.level } shouldBe listOf(LogLevel.warn, LogLevel.error)
    }

    @Test
    fun `a message that is not json is left to the priority`() {
        linesBody =
            """
            {"_time":"2026-08-25T09:29:45Z","_msg":"{ not json after all","priority":"4"}
            {"_time":"2026-08-25T09:29:44Z","_msg":"plain text","priority":"3"}
            {"_time":"2026-08-25T09:29:43Z","_msg":"plain text","priority":"7"}
            """.trimIndent()

        val lines = service.page(deployment(), page = 0, pageSize = 50, search = null, until = null, now = NOW).lines

        lines.map { it.level } shouldBe listOf(LogLevel.warn, LogLevel.error, LogLevel.debug)
    }

    // three sources say different things about the same record: the writer's own word wins over
    // what it wrote in the message, and both win over the journal's priority
    @Test
    fun `a field beats a json message, and both beat the priority`() {
        linesBody =
            """
            {"_time":"2026-08-25T09:29:45Z","_msg":"{\"level\":\"debug\"}","level":"error","priority":"6"}
            {"_time":"2026-08-25T09:29:44Z","_msg":"{\"level\":\"debug\"}","priority":"6"}
            """.trimIndent()

        val lines = service.page(deployment(), page = 0, pageSize = 50, search = null, until = null, now = NOW).lines

        lines.map { it.level } shouldBe listOf(LogLevel.error, LogLevel.debug)
    }

    @Test
    fun `a record that names no level anywhere has none`() {
        linesBody =
            """
            {"_time":"2026-08-25T09:29:45Z","_msg":"Booting"}
            {"_time":"2026-08-25T09:29:44Z","_msg":"Booting","level":"chatty","priority":"-"}
            """.trimIndent()

        val lines = service.page(deployment(), page = 0, pageSize = 50, search = null, until = null, now = NOW).lines

        lines.map { it.level } shouldBe listOf(null, null)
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

    private fun deployment(
        deploymentResourceId: DeploymentResourceId = DeploymentResourceId("dep000000001"),
        version: Int = 1,
    ): DeploymentEntity {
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
            instances = emptyList(),
            version = version,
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
            deletionRequested = null,
            deleted = null,
            health = detachedHealth(timestamp = NOW),
            status = detachedStatus(DeploymentStatus.idle, timestamp = NOW),
        )
    }

    companion object {
        private val NOW = Instant.parse("2026-08-25T09:30:00Z")

        /** One service in one environment under one tenant - what a read cannot widen past. */
        private const val STREAM =
            "_stream:{tenant_resource_id=\"tenant000001\",environment_resource_id=\"env000000001\"," +
                "service_resource_id=\"service00001\",scope=\"service\"}"

        private const val FILTER = "$STREAM deployment_resource_id:\"dep000000001\""
    }
}
