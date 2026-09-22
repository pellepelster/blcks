package de.solidblocks.cloud.controller.jobs

import de.solidblocks.base.SolidblocksJobsConfiguration
import de.solidblocks.base.entities.TenantId
import de.solidblocks.cloud.backend.status.EntityStatusService
import de.solidblocks.cloud.controller.testsupport.BackendServiceTest
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.db.tables.references.ENTITY_STATUS
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.status.ParentStatusReference
import de.solidblocks.cloud.model.tenants.TenantEntity
import de.solidblocks.cloud.model.tenants.TenantStatus
import de.solidblocks.cloud.model.tenants.TenantsRepository
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.jooq.DSLContext
import org.junit.jupiter.api.Test
import org.quartz.JobDataMap
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.ApplicationContext
import java.util.UUID

/**
 * What a status job records around its own run: the status the entity reads while the work is in
 * flight, and the status the work is handed as the one it started from.
 */
@BackendServiceTest
@DisableJobs
class BaseEntityStatusJobTest
    @Autowired
    constructor(
        private val applicationContext: ApplicationContext,
        private val tenantsRepository: TenantsRepository,
        private val entityStatusService: EntityStatusService,
        private val jobsConfiguration: SolidblocksJobsConfiguration,
        private val dsl: DSLContext,
    ) {
        /**
         * Makes the newest status of [entity] as old as a run that never finished leaves it. There
         * is no clock to move, thus the row is aged in place.
         */
        private fun abandon(entity: TenantEntity) {
            dsl
                .update(ENTITY_STATUS)
                .set(ENTITY_STATUS.TIMESTAMP, modelNow().minusSeconds(jobsConfiguration.lockDuration.seconds + 60))
                .where(ENTITY_STATUS.ENTITY.eq(entity.id.uuid))
                .execute()
        }

        /** Reports [result], and records what the entity looked like from inside the run. */
        private inner class TestStatusJob(
            private val result: TenantStatus,
            runningStatus: TenantStatus? = null,
            runOnStatuses: Set<TenantStatus> = TenantStatus.entries.toSet(),
            /** What happens to the entity while this run works, for the races the gate covers. */
            private val duringRun: (() -> Unit)? = null,
        ) : BaseEntityStatusJob<TenantEntity, TenantId, TenantStatus>(
                applicationContext,
                tenantsRepository,
                TestStatusJob::class,
                TenantStatus.error,
                runOnStatuses,
                runningStatus,
            ) {
            var ran = false
            var statusDuringRun: TenantStatus? = null
            var handedCurrentStatus: TenantStatus? = null

            override fun entityStatus(
                entity: TenantEntity,
                currentStatus: TenantStatus?,
                jobData: JobDataMap,
            ): TenantStatus {
                ran = true
                statusDuringRun = entityStatusService.latest(entity)?.status
                handedCurrentStatus = currentStatus
                duringRun?.invoke()
                return result
            }

            override fun parentEntity(entity: TenantEntity): ParentStatusReference<*>? = null

            override fun entityId(uuid: UUID) = TenantId(uuid)
        }

        @Test
        fun `a running status is what the entity reads while the job works`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            entityStatusService.updateStatus(tenant, TenantStatus.pending)

            val job = TestStatusJob(TenantStatus.idle, runningStatus = TenantStatus.working)
            job.executeForEntity(tenant, JobDataMap()) shouldBe true

            job.statusDuringRun shouldBe TenantStatus.working
            entityStatusService.latest(tenant)?.status shouldBe TenantStatus.idle
        }

        @Test
        fun `the work is handed the status from before the run, not the running one`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            entityStatusService.updateStatus(tenant, TenantStatus.pending)

            val job = TestStatusJob(TenantStatus.idle, runningStatus = TenantStatus.working)
            job.executeForEntity(tenant, JobDataMap())

            job.handedCurrentStatus shouldBe TenantStatus.pending
        }

        @Test
        fun `a job without a running status leaves the entity at its old status while it works`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            entityStatusService.updateStatus(tenant, TenantStatus.pending)

            val job = TestStatusJob(TenantStatus.idle)
            job.executeForEntity(tenant, JobDataMap())

            job.statusDuringRun shouldBe TenantStatus.pending
            entityStatusService.latest(tenant)?.status shouldBe TenantStatus.idle
        }

        @Test
        fun `an entity with no status row yet is handed no status to start from`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant

            val job = TestStatusJob(TenantStatus.idle, runningStatus = TenantStatus.working)
            job.executeForEntity(tenant, JobDataMap())

            job.handedCurrentStatus.shouldBeNull()
            job.statusDuringRun shouldBe TenantStatus.working
        }

        @Test
        fun `a job does not run for a status outside the ones it runs for`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            entityStatusService.updateStatus(tenant, TenantStatus.working)

            val job = TestStatusJob(TenantStatus.idle, runOnStatuses = TenantStatus.entries.toSet() - TenantStatus.working)
            job.executeForEntity(tenant, JobDataMap()) shouldBe true

            job.ran shouldBe false
            entityStatusService.latest(tenant)?.status shouldBe TenantStatus.working
        }

        @Test
        fun `a status is discarded when the entity moved out of those statuses while the job ran`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            entityStatusService.updateStatus(tenant, TenantStatus.pending)

            val job =
                TestStatusJob(
                    TenantStatus.idle,
                    runOnStatuses = TenantStatus.entries.toSet() - TenantStatus.working,
                    duringRun = { entityStatusService.updateStatus(tenant, TenantStatus.working) },
                )
            job.executeForEntity(tenant, JobDataMap()) shouldBe true

            job.ran shouldBe true
            entityStatusService.latest(tenant)?.status shouldBe TenantStatus.working
        }

        @Test
        fun `a working status left behind by a run that never finished is picked up`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            entityStatusService.updateStatus(tenant, TenantStatus.working)
            abandon(tenant)

            val job = TestStatusJob(TenantStatus.idle, runOnStatuses = TenantStatus.entries.toSet() - TenantStatus.working)
            job.executeForEntity(tenant, JobDataMap()) shouldBe true

            job.ran shouldBe true
            job.handedCurrentStatus shouldBe TenantStatus.working
            // The abandoned row is still the newest one while a job with no running status of its
            // own works, thus the run must not discard its own result over it.
            entityStatusService.latest(tenant)?.status shouldBe TenantStatus.idle
        }

        @Test
        fun `an old status that is not a working one is left alone`(modelTestbed: ModelTestbed) {
            val tenant = modelTestbed.tenantFixture().tenant
            entityStatusService.updateStatus(tenant, TenantStatus.pending)
            abandon(tenant)

            val job = TestStatusJob(TenantStatus.idle, runOnStatuses = TenantStatus.entries.toSet() - TenantStatus.pending)
            job.executeForEntity(tenant, JobDataMap()) shouldBe true

            // Only a working status says a run was in flight; the age of any other one says nothing.
            job.ran shouldBe false
            entityStatusService.latest(tenant)?.status shouldBe TenantStatus.pending
        }

        @Test
        fun `a running status outside the statuses the job runs for is refused`() {
            val exception =
                shouldThrow<IllegalArgumentException> {
                    TestStatusJob(
                        TenantStatus.idle,
                        runningStatus = TenantStatus.working,
                        runOnStatuses = setOf(TenantStatus.pending),
                    )
                }

            exception.message.toString() shouldContain "'runningStatus' working is not in 'runOnStatuses'"
        }
    }
