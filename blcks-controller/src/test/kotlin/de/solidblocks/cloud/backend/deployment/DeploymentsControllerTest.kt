package de.solidblocks.cloud.backend.deployment

import de.solidblocks.base.entities.DeploymentId
import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.controller.testsupport.tenantPrincipal
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.victorialogs.LogRecord
import de.solidblocks.victorialogs.LogsTenant
import de.solidblocks.victorialogs.VictoriaLogsException
import de.solidblocks.victorialogs.VictoriaLogsManager
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.reset
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.HttpStatus
import org.springframework.web.server.ResponseStatusException
import java.time.Instant
import java.util.UUID

/** The log store is the mock from BackendServiceTestConfiguration; what it answers is set per test. */
@BackendServiceTest
@DisableJobs
class DeploymentsControllerTest
    @Autowired
    constructor(
        private val controller: DeploymentsController,
        private val victoriaLogsManager: VictoriaLogsManager,
    ) {
        @BeforeEach
        fun resetLogStore() {
            reset(victoriaLogsManager)
        }

        private fun deployment(modelTestbed: ModelTestbed): Pair<ModelTestbed.ServiceFixture, UUID> {
            val fixture = modelTestbed.serviceFixture()
            val deployment =
                modelTestbed.deploymentsRepository.create(fixture.service.id, fixture.environment.id, adminPermissions(), version = 0)
            return fixture to deployment.id.uuid
        }

        // the elvises only satisfy kotlin's null checks; mockito records the matchers either way
        private fun anyQuery(query: String = anyString() ?: "") =
            victoriaLogsManager.query(
                query,
                any(Instant::class.java) ?: Instant.EPOCH,
                any(Instant::class.java) ?: Instant.EPOCH,
                any(),
                any(),
                any(LogsTenant::class.java) ?: LogsTenant.ROOT,
            )

        private fun stubQuery(vararg records: LogRecord) {
            `when`(anyQuery()).thenReturn(records.toList())
        }

        @Test
        fun `logs answers a page of the deployment's journal`(modelTestbed: ModelTestbed) {
            val (fixture, id) = deployment(modelTestbed)
            stubQuery(
                LogRecord(
                    Instant.parse("2026-08-25T09:29:45Z"),
                    "Started",
                    mapOf("priority" to "4", "level" to "ERROR", "unit" to "svc.service"),
                ),
            )

            val page =
                controller.logs(
                    tenantPrincipal(fixture.tenant),
                    id,
                    page = null,
                    pageSize = null,
                    search = null,
                    until = null,
                    since = null,
                    deploymentOnly = null,
                )

            page.lines shouldHaveSize 1
            page.lines.single().message shouldBe "Started"
            // the record's own word, not the level its priority would have named
            page.lines.single().level shouldBe LogLevel.error
            page.page shouldBe 0
            page.pageSize shouldBe DeploymentLogsService.DEFAULT_PAGE_SIZE
            // the end the following pages hand back
            page.windowEnd shouldBe page.windowStart.plus(DeploymentLogsService.WINDOW)
        }

        @Test
        fun `logs passes the search and the point in time through to the store`(modelTestbed: ModelTestbed) {
            val (fixture, id) = deployment(modelTestbed)
            stubQuery()
            val since = Instant.parse("2026-08-25T09:29:30Z")

            controller.logs(
                tenantPrincipal(fixture.tenant),
                id,
                page = null,
                pageSize = 20,
                search = "boot",
                until = null,
                since = since,
                deploymentOnly = null,
            )

            val query = ArgumentCaptor.forClass(String::class.java)
            verify(victoriaLogsManager).let { anyQuery(query.capture() ?: "") }
            val resourceId =
                modelTestbed.deploymentsRepository
                    .get(DeploymentId(id), adminPermissions())!!
                    .resourceId.id
            query.value shouldContain "_msg:i(\"boot\")"
            query.value shouldContain "_time:($since, "
            query.value shouldContain "deployment_resource_id:\"$resourceId\""
        }

        @Test
        fun `logs reads across the service's deployments when the switch is off`(modelTestbed: ModelTestbed) {
            val (fixture, id) = deployment(modelTestbed)
            stubQuery()

            // the live path, which asks the store once; the page path's filter is covered beside
            // the service that builds it
            controller.logs(
                tenantPrincipal(fixture.tenant),
                id,
                page = null,
                pageSize = null,
                search = null,
                until = null,
                since = Instant.parse("2026-08-25T09:29:30Z"),
                deploymentOnly = false,
            )

            val query = ArgumentCaptor.forClass(String::class.java)
            verify(victoriaLogsManager).let { anyQuery(query.capture() ?: "") }
            val resourceId =
                modelTestbed.deploymentsRepository
                    .get(DeploymentId(id), adminPermissions())!!
                    .resourceId.id
            query.value shouldNotContain "deployment_resource_id:"
            // the stream key is what still holds the read to one service in one environment
            query.value shouldContain "service_resource_id=\"${fixture.service.resourceId.id}\""
            query.value shouldNotContain resourceId
        }

        @Test
        fun `logs answers not found for a deployment of another tenant`(modelTestbed: ModelTestbed) {
            val (_, id) = deployment(modelTestbed)
            val other = modelTestbed.tenantFixture()

            val exception =
                shouldThrow<ResponseStatusException> {
                    controller.logs(tenantPrincipal(other.tenant), id, null, null, null, null, null, null)
                }

            exception.statusCode shouldBe HttpStatus.NOT_FOUND
        }

        @Test
        fun `logs refuses since together with until`(modelTestbed: ModelTestbed) {
            val (fixture, id) = deployment(modelTestbed)

            val exception =
                shouldThrow<ResponseStatusException> {
                    controller.logs(
                        tenantPrincipal(fixture.tenant),
                        id,
                        null,
                        null,
                        null,
                        until = Instant.now(),
                        since = Instant.now(),
                        deploymentOnly = null,
                    )
                }

            exception.statusCode shouldBe HttpStatus.BAD_REQUEST
        }

        @Test
        fun `logs refuses a page out of range`(modelTestbed: ModelTestbed) {
            val (fixture, id) = deployment(modelTestbed)

            shouldThrow<ResponseStatusException> {
                controller.logs(tenantPrincipal(fixture.tenant), id, page = -1, null, null, null, null, null)
            }.statusCode shouldBe HttpStatus.BAD_REQUEST
            shouldThrow<ResponseStatusException> {
                controller.logs(
                    tenantPrincipal(fixture.tenant),
                    id,
                    null,
                    pageSize = 0,
                    null,
                    null,
                    null,
                    null,
                )
            }.statusCode shouldBe HttpStatus.BAD_REQUEST
        }

        @Test
        fun `logs answers unavailable when the log store fails`(modelTestbed: ModelTestbed) {
            val (fixture, id) = deployment(modelTestbed)
            `when`(anyQuery()).thenThrow(VictoriaLogsException(500, "down"))

            val exception =
                shouldThrow<ResponseStatusException> {
                    controller.logs(tenantPrincipal(fixture.tenant), id, null, null, null, null, null, null)
                }

            exception.statusCode shouldBe HttpStatus.SERVICE_UNAVAILABLE
        }
    }
