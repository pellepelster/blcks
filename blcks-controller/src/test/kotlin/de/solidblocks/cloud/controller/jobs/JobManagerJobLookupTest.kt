package de.solidblocks.cloud.controller.jobs

import de.solidblocks.base.SolidblocksJobsConfiguration
import de.solidblocks.cloud.backend.Constants.JOB_DATA_ENTITY_ID_KEY
import de.solidblocks.cloud.backend.Constants.jobGroupName
import de.solidblocks.cloud.backend.deployment.DeploymentDiffJob
import de.solidblocks.cloud.controller.testsupport.TestEntities
import de.solidblocks.cloud.controller.testsupport.anyArg
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import org.jooq.DSLContext
import org.junit.jupiter.api.Test
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers
import org.mockito.BDDMockito.given
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.quartz.JobDetail
import org.quartz.JobKey
import org.quartz.Scheduler
import org.quartz.Trigger
import org.springframework.core.env.Environment

/**
 * What [JobManager] does with a job key whose detail is already gone.
 *
 * A group listing and the read of a detail are two calls on the scheduler, and a delete runs
 * between them: [JobManager.stopAndDeleteAllJobsForEntity] empties a group from the thread that
 * asked for it, and [JobManager.deleteAllJobsFor] does the same for a purged tenant. Quartz
 * answers null for a key it no longer holds.
 *
 * The scheduler is a mock, because the window between the two calls is what is under test and a
 * real scheduler cannot be held open inside it.
 */
class JobManagerJobLookupTest {
    private val scheduler = mock(Scheduler::class.java)

    private val jobManager =
        JobManager(
            scheduler,
            mock(DSLContext::class.java),
            mock(Environment::class.java),
            SolidblocksJobsConfiguration(),
        )

    private val entity = TestEntities.DEPLOYMENT

    /**
     * The whole group went between the listing and the read, which is what a delete of every job of
     * the entity leaves behind. The key answers null, and the manager builds the job it was asked
     * for rather than failing on it.
     */
    @Test
    fun `a key whose detail is already gone is dropped and the job is built anew`() {
        val key = JobKey.jobKey("DeploymentDiffJob", jobGroupName(entity))
        given(scheduler.getJobKeys(anyArg())).willReturn(setOf(key))
        given(scheduler.getJobDetail(key)).willReturn(null)

        jobManager.scheduleOneShot(entity, DeploymentDiffJob::class.java)

        val scheduled = scheduledJobs()
        scheduled.keys shouldHaveSize 1

        val built = scheduled.keys.first()
        built.jobClass shouldBe DeploymentDiffJob::class.java
        built.jobDataMap.getString(JOB_DATA_ENTITY_ID_KEY) shouldBe entity.id.uuid.toString()
    }

    /** One of two keys went; the one that is still there is the job the manager keeps. */
    @Test
    fun `a key whose detail is gone does not hide the job that is still there`() {
        val gone = JobKey.jobKey("Gone", jobGroupName(entity))
        val kept = JobKey.jobKey("DeploymentDiffJob", jobGroupName(entity))
        val keptDetail = mock(JobDetail::class.java)
        given(keptDetail.jobClass).willReturn(DeploymentDiffJob::class.java)

        given(scheduler.getJobKeys(anyArg())).willReturn(linkedSetOf(gone, kept))
        given(scheduler.getJobDetail(gone)).willReturn(null)
        given(scheduler.getJobDetail(kept)).willReturn(keptDetail)

        jobManager.scheduleOneShot(entity, DeploymentDiffJob::class.java)

        scheduledJobs().keys.first() shouldBe keptDetail
    }

    @Suppress("UNCHECKED_CAST")
    private fun scheduledJobs(): Map<JobDetail, Set<Trigger>> {
        val captor = ArgumentCaptor.forClass(Map::class.java) as ArgumentCaptor<Map<JobDetail, Set<Trigger>>>

        verify(scheduler).scheduleJobs(captor.capture(), ArgumentMatchers.eq(true))

        return captor.value
    }
}
