package de.solidblocks.cloud.controller.jobs

import de.solidblocks.cloud.backend.environment.EnvironmentService
import de.solidblocks.cloud.controller.service.ServiceService
import de.solidblocks.cloud.controller.tenant.TenantService
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.model.extension.ModelTestbed
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import org.jooq.DSLContext
import org.junit.jupiter.api.Test
import org.quartz.Scheduler
import org.quartz.impl.matchers.GroupMatcher
import org.springframework.beans.factory.annotation.Autowired

@BackendServiceTest
class SchemaCleanupTest
    @Autowired
    constructor(
        private val scheduler: Scheduler,
        private val dsl: DSLContext,
        private val tenantService: TenantService,
        private val environmentService: EnvironmentService,
        private val serviceService: ServiceService,
    ) {
        @Test
        fun `the wipe empties the schema with jobs scheduled for everything in it`(modelTestbed: ModelTestbed) {
            modelTestbed.serviceFixture()
            tenantService.createJobs()
            environmentService.createJobs()
            serviceService.createJobs()
            scheduledGroups().shouldNotBeEmpty()

            modelTestbed.cleanAllTables()

            rowCount("tenants") shouldBe 0
            rowCount("services") shouldBe 0
            scheduledGroups().shouldBeEmpty()
        }

        @Test
        fun `the wipe leaves the scheduler running`(modelTestbed: ModelTestbed) {
            modelTestbed.cleanAllTables()

            scheduler.isStarted shouldBe true
            scheduler.isInStandbyMode shouldBe false
        }

        private fun scheduledGroups() = scheduler.getJobKeys(GroupMatcher.anyGroup()).toList()

        private fun rowCount(table: String) = dsl.fetchOne("select count(*) from \"$table\"")!!.get(0, Int::class.java)
    }

@BackendServiceTest
@DisableJobs
class SchemaCleanupWithDisabledJobsTest
    @Autowired
    constructor(
        private val scheduler: Scheduler,
    ) {
        @Test
        fun `the wipe leaves a scheduler that never ran stopped`(modelTestbed: ModelTestbed) {
            scheduler.isStarted shouldBe false

            modelTestbed.cleanAllTables()

            scheduler.isStarted shouldBe false
        }
    }
