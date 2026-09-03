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

/**
 * The wipe against a context whose scheduler is running, which is the state that made the
 * integration suite impossible to run twice: a run that ends badly leaves rows, the next run's
 * context creates jobs for them at boot, and those jobs write into the schema the first test is
 * emptying. The wipe is one transaction, so a single row written under it rolls the whole wipe
 * back and hands the run after that the same populated database.
 */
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
        /**
         * `createJobs` is what each service runs at boot, so calling it over an estate the wipe
         * has not seen yet puts the scheduler in the state a second run boots into.
         */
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
            // and nothing is left to write into the schema that was just emptied
            scheduledGroups().shouldBeEmpty()
        }

        /** The wipe stops the scheduler; a scheduler that was running has to be running after it. */
        @Test
        fun `the wipe leaves the scheduler running`(modelTestbed: ModelTestbed) {
            modelTestbed.cleanAllTables()

            scheduler.isStarted shouldBe true
            scheduler.isInStandbyMode shouldBe false
        }

        private fun scheduledGroups() = scheduler.getJobKeys(GroupMatcher.anyGroup()).toList()

        private fun rowCount(table: String) = dsl.fetchOne("select count(*) from \"$table\"")!!.get(0, Int::class.java)
    }

/**
 * A context that was configured not to run its jobs must not be started by a wipe - it would set
 * going exactly the jobs the test asked to be left alone.
 */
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
