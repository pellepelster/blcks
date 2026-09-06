package de.solidblocks.cloud.backend.log

import de.solidblocks.cloud.controller.jobs.DisableJobs
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.controller.testsupport.tenantPrincipal
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.HttpStatus
import org.springframework.web.server.ResponseStatusException

/** Page and page size reach the query as its offset and its limit, so the endpoints bound them. */
@BackendServiceTest
@DisableJobs
class ActivityLogControllerTest
    @Autowired
    constructor(
        private val controller: ActivityLogController,
        private val activityLogService: ActivityLogService,
    ) {
        @Test
        fun `the tenant log refuses a page out of range`(modelTestbed: ModelTestbed) {
            val principal = tenantPrincipal(modelTestbed.tenantFixture().tenant)

            shouldThrow<ResponseStatusException> {
                controller.listForTenant(principal, page = -1, pageSize = null, since = null)
            }.statusCode shouldBe HttpStatus.BAD_REQUEST
            shouldThrow<ResponseStatusException> {
                controller.listForTenant(principal, page = null, pageSize = 0, since = null)
            }.statusCode shouldBe HttpStatus.BAD_REQUEST
            shouldThrow<ResponseStatusException> {
                controller.listForTenant(
                    principal,
                    page = null,
                    pageSize = ActivityLogService.MAX_PAGE_SIZE + 1,
                    since = null,
                )
            }.statusCode shouldBe HttpStatus.BAD_REQUEST
        }

        @Test
        fun `the resource log refuses a page out of range`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            val principal = tenantPrincipal(tenant)

            shouldThrow<ResponseStatusException> {
                controller.list(principal, tenant.id.uuid, page = -1, pageSize = null, since = null, environment = null)
            }.statusCode shouldBe HttpStatus.BAD_REQUEST
            shouldThrow<ResponseStatusException> {
                controller.list(
                    principal,
                    tenant.id.uuid,
                    page = null,
                    pageSize = ActivityLogService.MAX_PAGE_SIZE + 1,
                    since = null,
                    environment = null,
                )
            }.statusCode shouldBe HttpStatus.BAD_REQUEST
        }

        @Test
        fun `the tenant log answers the page it was asked for`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            activityLogService.log(tenant, ActivityLogSeverity.info, "did a thing")

            val page = controller.listForTenant(tenantPrincipal(tenant), page = 0, pageSize = 1, since = null)

            page.page shouldBe 0
            page.pageSize shouldBe 1
            page.entries.size shouldBe 1
        }

        @Test
        fun `the tenant log defaults the page and its size`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            val page = controller.listForTenant(tenantPrincipal(tenant), page = null, pageSize = null, since = null)

            page.page shouldBe ActivityLogService.DEFAULT_PAGE
            page.pageSize shouldBe ActivityLogService.DEFAULT_PAGE_SIZE
        }

        @Test
        fun `the largest page size is accepted`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            val page =
                controller.listForTenant(
                    tenantPrincipal(tenant),
                    page = null,
                    pageSize = ActivityLogService.MAX_PAGE_SIZE,
                    since = null,
                )

            page.pageSize shouldBe ActivityLogService.MAX_PAGE_SIZE
        }
    }
