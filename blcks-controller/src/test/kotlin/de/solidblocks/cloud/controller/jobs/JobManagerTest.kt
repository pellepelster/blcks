package de.solidblocks.cloud.controller.jobs

import de.solidblocks.base.SolidblocksJobsConfiguration
import de.solidblocks.cloud.backend.Constants.jobGroupName
import de.solidblocks.cloud.backend.deployment.DeploymentDiffJob
import de.solidblocks.cloud.backend.status.EntityStatusService
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.tenants.TenantEntity
import de.solidblocks.cloud.model.tenants.TenantPurgeRepository
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.awaitility.kotlin.atMost
import org.awaitility.kotlin.await
import org.awaitility.kotlin.until
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.quartz.Scheduler
import org.quartz.TriggerKey
import org.quartz.impl.matchers.GroupMatcher
import org.springframework.beans.factory.annotation.Autowired
import java.time.Duration

/**
 * Long enough that two fire times computed from `now` differ by more than the millisecond a
 * [java.util.Date] compares at, short enough not to slow the suite.
 */
private const val RESCHEDULE_GAP_MILLIS = 50L

/**
 * The drain is what makes "the jobs are gone" true, so these run against the real scheduler: the
 * job executes on a quartz worker while the test drains it from its own thread.
 */
@BackendServiceTest
class JobManagerTest
    @Autowired
    constructor(
        private val jobManager: JobManager,
        private val scheduler: Scheduler,
        private val entityStatusService: EntityStatusService,
        private val tenantPurgeRepository: TenantPurgeRepository,
        private val dslContext: org.jooq.DSLContext,
        private val springEnvironment: org.springframework.core.env.Environment,
    ) {
        /**
         * The jitter is off under test (see `application-test.yml`), so the tests that measure a
         * phase build a manager of their own on the shared scheduler rather than a second spring
         * context. Half the interval makes a collision between two entities unlikely enough.
         */
        private val jittered =
            JobManager(scheduler, dslContext, springEnvironment, SolidblocksJobsConfiguration(jitterFactor = 0.5))

        @BeforeEach
        fun resetJobState() = DrainTestJobState.reset()

        private fun jobKeys(entity: TenantEntity) = scheduler.getJobKeys(GroupMatcher.jobGroupEquals(jobGroupName(entity)))

        @Test
        fun `an entity without jobs drains immediately`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            jobManager.stopAndDeleteAllJobsForEntity(tenant) shouldBe true
        }

        @Test
        fun `deleting by id finds a deployment's jobs, whose group is not named after the id`(modelTestbed: ModelTestbed) {
            val fixture = modelTestbed.serviceFixture()
            val deployment =
                modelTestbed.deploymentsRepository.create(
                    fixture.service.id,
                    fixture.environment.id,
                    adminPermissions(),
                    version = 0,
                )
            jobManager.createAndScheduleJob(deployment, DeploymentDiffJob::class.java, interval = 3600)
            scheduler.getJobKeys(GroupMatcher.jobGroupEquals(jobGroupName(deployment))).shouldNotBeEmptyGroup()

            jobManager.deleteAllJobsFor(deployment.id.uuid)

            scheduler.getJobKeys(GroupMatcher.jobGroupEquals(jobGroupName(deployment))).shouldBeEmpty()
        }

        @Test
        fun `a job whose entity is gone removes itself instead of firing forever`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            tenantPurgeRepository.purge(tenant.id)

            jobManager.createAndScheduleJob(tenant, CooperativeTestJob::class.java, interval = 1)

            await atMost Duration.ofSeconds(10) until { jobKeys(tenant).isEmpty() }
            // it never got as far as running: there was no entity to run for
            DrainTestJobState.started.count shouldBe 1
        }

        /**
         * The drain pauses the group to empty it, and quartz holds that against the group rather
         * than the jobs, so a trigger scheduled into it afterwards is stored paused and never
         * fires. A deployment's destroy job and a superseding deployment's diff job are both that.
         */
        @Test
        fun `a job scheduled after a drain of the same group still runs`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            jobManager.createAndScheduleJob(tenant, StubbornTestJob::class.java, interval = 3600)
            jobManager.stopAndDeleteAllJobsForEntity(tenant) shouldBe true

            jobManager.scheduleOneShot(tenant, CooperativeTestJob::class.java)

            DrainTestJobState.awaitStarted() shouldBe true
        }

        @Test
        fun `a job whose entity is retired removes itself without running`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            jobManager.createAndScheduleJob(tenant, RetiredTestJob::class.java, interval = 1)

            await atMost Duration.ofSeconds(10) until { jobKeys(tenant).isEmpty() }
            // the entity is there, but no longer this job's to work on
            DrainTestJobState.started.count shouldBe 1
            DrainTestJobState.completedNormally.get() shouldBe false
        }

        @Test
        fun `draining removes the jobs so nothing fires again`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            jobManager.createAndScheduleJob(tenant, CooperativeTestJob::class.java, interval = 3600)
            jobKeys(tenant).shouldNotBeEmptyGroup()

            jobManager.stopAndDeleteAllJobsForEntity(tenant) shouldBe true

            jobKeys(tenant).shouldBeEmpty()
        }

        @Test
        fun `draining interrupts a running job and returns once it stopped`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            jobManager.scheduleOneShot(tenant, CooperativeTestJob::class.java)
            DrainTestJobState.awaitStarted() shouldBe true

            jobManager.stopAndDeleteAllJobsForEntity(tenant) shouldBe true

            DrainTestJobState.interrupted.get() shouldBe true
            DrainTestJobState.completedNormally.get() shouldBe false
            scheduler.currentlyExecutingJobs.filter { it.jobDetail.key.group == jobGroupName(tenant) }.shouldBeEmpty()
        }

        @Test
        fun `draining reports failure when a job ignores the interrupt`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            jobManager.scheduleOneShot(tenant, StubbornTestJob::class.java)
            DrainTestJobState.awaitStarted() shouldBe true

            val drained = jobManager.stopAndDeleteAllJobsForEntity(tenant, timeout = Duration.ofMillis(500))

            drained shouldBe false
            // the run really did outlive the call, which is what `false` is reporting
            DrainTestJobState.completedNormally.get() shouldBe false
            DrainTestJobState.release.countDown()
        }

        @Test
        fun `a failed drain hands the jobs back instead of leaving the entity without them`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            jobManager.createAndScheduleJob(tenant, StubbornTestJob::class.java, interval = 3600)
            DrainTestJobState.awaitStarted() shouldBe true

            jobManager.stopAndDeleteAllJobsForEntity(tenant, timeout = Duration.ofMillis(500)) shouldBe false

            // a caller aborting on `false` relies on this: the entity is still owned by its jobs
            jobKeys(tenant).shouldNotBeEmptyGroup()

            // and once the run lets go, the same drain succeeds and the group really empties
            DrainTestJobState.release.countDown()
            jobManager.stopAndDeleteAllJobsForEntity(tenant) shouldBe true
            jobKeys(tenant).shouldBeEmpty()
        }

        @Test
        fun `draining one entity leaves the jobs of another alone`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            val other = modelTestbed.tenantFixture().tenant
            jobManager.createAndScheduleJob(tenant, CooperativeTestJob::class.java, interval = 3600)
            jobManager.createAndScheduleJob(other, CooperativeTestJob::class.java, interval = 3600)

            jobManager.stopAndDeleteAllJobsForEntity(tenant) shouldBe true

            jobKeys(tenant).shouldBeEmpty()
            jobKeys(other).shouldNotBeEmptyGroup()
        }

        @Test
        fun `an interrupted status job records no status`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            entityStatusService.latestRaw(tenant.id).shouldBeNull()
            jobManager.scheduleOneShot(tenant, InterruptibleStatusTestJob::class.java)
            DrainTestJobState.awaitStarted() shouldBe true

            jobManager.stopAndDeleteAllJobsForEntity(tenant) shouldBe true

            // Neither the job's own status nor the error the generic catch would have recorded:
            // the entity was retired, so the run leaves nothing behind.
            entityStatusService.latestRaw(tenant.id).shouldBeNull()
            DrainTestJobState.completedNormally.get() shouldBe false
        }

        @Test
        fun `two entities on one interval do not fire together`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            val other = modelTestbed.tenantFixture().tenant

            jittered.createAndScheduleJob(tenant, CooperativeTestJob::class.java, interval = 3600)
            jittered.createAndScheduleJob(other, CooperativeTestJob::class.java, interval = 3600)

            nextFireTime(tenant, CooperativeTestJob::class.java) shouldNotBe nextFireTime(other, CooperativeTestJob::class.java)
        }

        @Test
        fun `an entity keeps its phase when its jobs are built again`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            jittered.createAndScheduleJob(tenant, CooperativeTestJob::class.java, interval = 3600)
            val first = nextFireTime(tenant, CooperativeTestJob::class.java)

            // What a restart does: the same job is scheduled again, and the fire must not move
            // further away every round.
            jittered.createAndScheduleJob(tenant, CooperativeTestJob::class.java, interval = 3600)

            nextFireTime(tenant, CooperativeTestJob::class.java) shouldBe first
        }

        /**
         * The one above passes on its own whenever both calls land in the same millisecond, which
         * is what hid the drift: the phase was measured from `now`, so the fire moved by however
         * long the two calls were apart. This one puts a measurable gap between them.
         */
        @Test
        fun `a job scheduled again later keeps the fire it already had`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            jittered.createAndScheduleJob(tenant, CooperativeTestJob::class.java, interval = 3600)
            val first = nextFireTime(tenant, CooperativeTestJob::class.java)

            Thread.sleep(RESCHEDULE_GAP_MILLIS)
            jittered.createAndScheduleJob(tenant, CooperativeTestJob::class.java, interval = 3600)

            nextFireTime(tenant, CooperativeTestJob::class.java) shouldBe first
        }

        @Test
        fun `a job asked for now fires without waiting for its phase`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            jittered.createAndScheduleJobNow(tenant, CooperativeTestJob::class.java, interval = 3600)

            DrainTestJobState.awaitStarted() shouldBe true
            jobManager.stopAndDeleteAllJobsForEntity(tenant) shouldBe true
        }

        private fun nextFireTime(
            entity: TenantEntity,
            jobClazz: Class<*>,
        ) = scheduler
            .getTrigger(TriggerKey.triggerKey(jobClazz.simpleName, jobGroupName(entity)))
            .nextFireTime

        private fun Set<org.quartz.JobKey>.shouldNotBeEmptyGroup() {
            (this.size > 0) shouldBe true
        }
    }
