package de.solidblocks.cloud.backend.status

import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.servers.ServerStatus
import de.solidblocks.cloud.model.tenants.TenantEntity
import de.solidblocks.cloud.model.tenants.TenantStatus
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired

@BackendServiceTest
class EntityStatusServiceTest
    @Autowired
    constructor(
        private val entityStatusService: EntityStatusService,
        private val activityLogService: ActivityLogService,
    ) {
        private fun statusChanges(entity: TenantEntity) =
            activityLogService
                .logs(adminPermissions(), entity.id)
                .items
                .filter { it.line.contains("status changed") }

        @Test
        fun `logs a status change with the previous and the new status`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            entityStatusService.updateStatus(tenant, TenantStatus.idle)
            entityStatusService.updateStatus(tenant, TenantStatus.error)

            val entries = statusChanges(tenant)
            entries shouldHaveSize 1
            entries.first().line shouldBe "provisioner for ${tenant.logText()} status changed from idle to error"
        }

        @Test
        fun `does not log the first status of an entity`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            entityStatusService.updateStatus(tenant, TenantStatus.idle)

            statusChanges(tenant).shouldBeEmpty()
            entityStatusService.latest(tenant).shouldNotBeNull().status shouldBe TenantStatus.idle
        }

        @Test
        fun `does not log a transition out of unknown`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            entityStatusService.updateStatus(tenant, TenantStatus.unknown)
            entityStatusService.updateStatus(tenant, TenantStatus.idle)

            statusChanges(tenant).shouldBeEmpty()
        }

        @Test
        fun `does not log when the status is unchanged`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            entityStatusService.updateStatus(tenant, TenantStatus.idle)
            entityStatusService.updateStatus(tenant, TenantStatus.idle)
            entityStatusService.updateStatus(tenant, TenantStatus.idle)

            statusChanges(tenant).shouldBeEmpty()
        }

        @Test
        fun `an unchanged status writes no new row`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            entityStatusService.updateStatus(tenant, TenantStatus.idle)
            val first = entityStatusService.latest(tenant).shouldNotBeNull()

            entityStatusService.updateStatus(tenant, TenantStatus.idle)

            // A diff runs every few seconds; a row per run would grow the table without bound now
            // that nothing clears it on boot. The row id says whether one was appended.
            entityStatusService.latest(tenant).shouldNotBeNull().id shouldBe first.id
        }

        @Test
        fun `a changed status writes a new row`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            entityStatusService.updateStatus(tenant, TenantStatus.idle)
            val first = entityStatusService.latest(tenant).shouldNotBeNull()

            entityStatusService.updateStatus(tenant, TenantStatus.error)

            val latest = entityStatusService.latest(tenant).shouldNotBeNull()
            latest.id shouldNotBe first.id
            latest.status shouldBe TenantStatus.error
        }

        @Test
        fun `wasEver answers from the timeline, not from the status now`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            entityStatusService.wasEver(tenant, TenantStatus.idle) shouldBe false

            entityStatusService.updateStatus(tenant, TenantStatus.idle)
            entityStatusService.updateStatus(tenant, TenantStatus.error)

            entityStatusService.wasEver(tenant, TenantStatus.idle) shouldBe true
            entityStatusService.wasEver(tenant, TenantStatus.pending) shouldBe false
        }

        @Test
        fun `records a transition into error with error severity`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            entityStatusService.updateStatus(tenant, TenantStatus.pending)
            entityStatusService.updateStatus(tenant, TenantStatus.error)

            statusChanges(tenant).first().severity shouldBe ActivityLogSeverity.error
        }

        @Test
        fun `records a transition into a pending status with info severity`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            entityStatusService.updateStatus(tenant, TenantStatus.idle)
            entityStatusService.updateStatus(tenant, TenantStatus.pending)

            statusChanges(tenant).first().severity shouldBe ActivityLogSeverity.info
        }

        @Test
        fun `records a transition into a working status with info severity`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            entityStatusService.updateStatus(tenant, TenantStatus.pending)
            entityStatusService.updateStatus(tenant, TenantStatus.working)

            statusChanges(tenant).first().severity shouldBe ActivityLogSeverity.info
        }

        @Test
        fun `records a recovery as an informational entry`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            entityStatusService.updateStatus(tenant, TenantStatus.error)
            entityStatusService.updateStatus(tenant, TenantStatus.idle)

            val entry = statusChanges(tenant).first()
            entry.severity shouldBe ActivityLogSeverity.info
            entry.line shouldBe "provisioner for ${tenant.logText()} status changed from error to idle"
        }

        @Test
        fun `attaches the entry to every resource level of the entity`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val server = fixture.server

            entityStatusService.updateStatus(server, ServerStatus.pending)
            entityStatusService.updateStatus(server, ServerStatus.idle)

            val entry =
                activityLogService
                    .logs(adminPermissions(), server.id)
                    .items
                    .first { it.line.contains("status changed") }

            entry.line shouldBe "provisioner for ${server.logText()} status changed from pending to idle"
            entry.server?.id shouldBe server.id
            entry.environment?.id shouldBe fixture.environment.id
            entry.tenant?.id shouldBe fixture.tenant.id
        }
    }
