package de.solidblocks.cloud.controller.jobs

import de.solidblocks.base.entities.Entity
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.backend.status.EntityStatusService
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.model.environments.EnvironmentStatus
import de.solidblocks.cloud.model.environments.EnvironmentsRepository
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.tenants.TenantStatus
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired

/** What the boot reset does to an entity that a run left at `working`. */
@BackendServiceTest
@DisableJobs
class InterruptedRunResetTest
    @Autowired
    constructor(
        private val reset: InterruptedRunReset,
        private val entityStatusService: EntityStatusService,
        private val activityLogService: ActivityLogService,
        private val environmentsRepository: EnvironmentsRepository,
    ) {
        private fun resetEntries(entity: Entity<*>) =
            activityLogService
                .logs(adminPermissions(), entity.id)
                .items
                .filter { it.line.contains("when the controller stopped") }

        @Test
        fun `sets a working entity to pending and logs a warning`(modelTestbed: ModelTestbed) {
            val (tenant, environment) = modelTestbed.tenantFixture()
            entityStatusService.updateStatus(tenant, TenantStatus.working)
            entityStatusService.updateStatus(environment, EnvironmentStatus.working)

            reset.resetInterruptedRuns()

            entityStatusService.latest(tenant).shouldNotBeNull().status shouldBe TenantStatus.pending
            entityStatusService.latest(environment).shouldNotBeNull().status shouldBe EnvironmentStatus.pending

            val entries = resetEntries(environment)
            entries shouldHaveSize 1
            entries.first().severity shouldBe ActivityLogSeverity.warning
            entries.first().line shouldBe
                "${environment.logText()} was 'working' when the controller stopped, its status is reset to 'pending'"
        }

        @Test
        fun `keeps a status that is not working`(modelTestbed: ModelTestbed) {
            val (tenant, environment) = modelTestbed.tenantFixture()
            entityStatusService.updateStatus(tenant, TenantStatus.error)
            entityStatusService.updateStatus(environment, EnvironmentStatus.idle)

            reset.resetInterruptedRuns()

            entityStatusService.latest(tenant).shouldNotBeNull().status shouldBe TenantStatus.error
            entityStatusService.latest(environment).shouldNotBeNull().status shouldBe EnvironmentStatus.idle
            resetEntries(tenant).shouldBeEmpty()
            resetEntries(environment).shouldBeEmpty()
        }

        @Test
        fun `keeps working on an entity with a delete request, its destroy job takes it back`(modelTestbed: ModelTestbed) {
            val environment = modelTestbed.tenantFixture().environment
            entityStatusService.updateStatus(environment, EnvironmentStatus.working)
            environmentsRepository.requestDeletion(environment.id, adminPermissions())

            reset.resetInterruptedRuns()

            entityStatusService.latest(environment).shouldNotBeNull().status shouldBe EnvironmentStatus.working
            resetEntries(environment).shouldBeEmpty()
        }
    }
