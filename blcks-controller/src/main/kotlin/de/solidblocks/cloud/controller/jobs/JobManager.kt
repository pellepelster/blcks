package de.solidblocks.cloud.controller.jobs

import de.solidblocks.base.entities.Entity
import de.solidblocks.base.entities.EntityId
import de.solidblocks.cloud.backend.Constants.JOB_DATA_ENTITY_ID_KEY
import de.solidblocks.cloud.backend.Constants.jobGroupName
import de.solidblocks.cloud.backend.Constants.jobName
import de.solidblocks.cloud.backend.Constants.triggerName
import de.solidblocks.core.utils.isOpenApiProfile
import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.annotation.PostConstruct
import org.jooq.DSLContext
import org.quartz.Job
import org.quartz.JobBuilder
import org.quartz.JobDataMap
import org.quartz.JobDetail
import org.quartz.Scheduler
import org.quartz.SimpleScheduleBuilder.simpleSchedule
import org.quartz.SimpleTrigger
import org.quartz.TriggerBuilder
import org.quartz.TriggerKey
import org.quartz.impl.matchers.GroupMatcher
import org.springframework.core.env.Environment
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager
import java.time.Duration
import java.time.Instant
import java.util.Date
import java.util.UUID

@Component
class JobManager(
    val scheduler: Scheduler,
    val dslContext: DSLContext,
    private val environment: Environment,
) {
    private val logger = KotlinLogging.logger {}

    private fun afterCommitOrNow(block: () -> Unit) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(
                object : TransactionSynchronization {
                    // Must not throw: the transaction is committed, so an exception here would
                    // report an operation that succeeded as failed.
                    override fun afterCommit() {
                        try {
                            block()
                        } catch (e: Exception) {
                            logger.error(e) { "scheduling job after commit failed" }
                        }
                    }
                },
            )
        } else {
            block()
        }
    }

    /**
     * Re-creates the recurring jobs of everything that exists, for a service to call from
     * `@PostConstruct`. Quartz keeps its jobs in memory, so an entity created before the last
     * restart would never be scheduled again.
     *
     * Skipped under the openapi profile, which boots the app to dump the spec and has no database
     * to list [entities] from.
     */
    fun <T : Entity<ID>, ID : EntityId> createJobsForExisting(
        label: String,
        entities: () -> List<T>,
        createJobs: (T) -> Unit,
    ) {
        if (environment.isOpenApiProfile()) {
            return
        }

        val existing = entities()
        if (existing.isEmpty()) {
            return
        }

        logger.info { "creating jobs for ${existing.size} existing $label(s)" }
        existing.forEach(createJobs)
    }

    /**
     * Schedules [jobClazz] for [entity] on a repeating [interval], creating the job if the entity
     * has none. Every recurring job goes through here, diff jobs included.
     */
    fun <T : Entity<ID>, ID : EntityId> createAndScheduleJob(
        entity: T,
        jobClazz: Class<out BaseEntityJob<T, ID>>,
        interval: Int,
    ) {
        afterCommitOrNow {
            val trigger =
                TriggerBuilder
                    .newTrigger()
                    .withIdentity(jobName(jobClazz), jobGroupName(entity))
                    .withSchedule(simpleSchedule().repeatForever().withIntervalInSeconds(interval))

            scheduler.scheduleJobs(mapOf(ensureJob(jobClazz, entity) to setOf(trigger.build())), true)
        }
    }

    /**
     * Points the repeating trigger of [jobClazz] for [entity] at a new [interval], with the next
     * fire one interval away. A no-op when there is no such trigger or it already runs at that
     * cadence, so a caller may invoke it after every run.
     */
    fun <T : Entity<ID>, ID : EntityId> rescheduleJob(
        entity: T,
        jobClazz: Class<out BaseEntityJob<T, ID>>,
        interval: Int,
    ) {
        val triggerKey = TriggerKey.triggerKey(jobName(jobClazz), jobGroupName(entity))
        val current = scheduler.getTrigger(triggerKey) as? SimpleTrigger ?: return
        if (current.repeatInterval == interval * 1000L) {
            return
        }

        logger.info { "rescheduling ${jobClazz.name} for ${entity.logText()} to a $interval second interval" }
        scheduler.rescheduleJob(
            triggerKey,
            TriggerBuilder
                .newTrigger()
                .withIdentity(triggerKey)
                .startAt(Date.from(Instant.now().plusSeconds(interval.toLong())))
                .withSchedule(simpleSchedule().repeatForever().withIntervalInSeconds(interval))
                .build(),
        )
    }

    fun <T : Entity<ID>, ID : EntityId> deleteAllJobsForEntity(entity: T) {
        deleteAllJobsInGroup(jobGroupName(entity))
    }

    /**
     * Deletes every job scheduled for the entity with [id]; the tenant wipe only has raw ids.
     *
     * Matched on the entity id in the job data, not on the group: a deployment's group is named
     * after its service and environment (see [jobGroupName]), so a lookup by group would leave a
     * purged deployment's jobs firing until the next restart.
     */
    fun deleteAllJobsFor(id: UUID) {
        val entityId = id.toString()

        scheduler
            .getJobKeys(GroupMatcher.anyGroup())
            .filter { scheduler.getJobDetail(it)?.jobDataMap?.getString(JOB_DATA_ENTITY_ID_KEY) == entityId }
            .forEach { scheduler.deleteJob(it) }
    }

    private fun deleteAllJobsInGroup(group: String) {
        scheduler.getJobKeys(GroupMatcher.jobGroupEquals(group)).forEach {
            scheduler.deleteJob(it)
        }
    }

    /**
     * Removes every job of [entity] from the scheduler and waits for the runs in flight to stop.
     * Returns whether the group was empty within [timeout]; `false` means a run outlived the call
     * and still reconciles state the entity no longer owns.
     *
     * A pause stops future fires only, so started runs are interrupted through
     * [org.quartz.InterruptableJob], which every [BaseEntityJob] implements. Interruption is
     * cooperative: a job stops at its next [BaseEntityJob.checkInterrupted].
     *
     * Synchronous, not after the commit: the caller needs the answer now. That is also why a job
     * no longer guards itself against outliving its entity.
     *
     * The group is left unpaused either way, so the caller can schedule into it again; see the
     * resume below.
     *
     * Must not be called from inside a job of [entity]'s own group: the drain would wait for its
     * own caller and time out.
     */
    fun <T : Entity<ID>, ID : EntityId> stopAndDeleteAllJobsForEntity(
        entity: T,
        timeout: Duration = DEFAULT_DRAIN_TIMEOUT,
    ): Boolean {
        logger.info { "stopping and deleting all jobs for ${entity.logText()}" }

        val group = jobGroupName(entity)

        // Paused, not deleted, while the drain runs: nothing fires while the group empties, and a
        // timed-out drain hands it back untouched. Deleting up front would leave a caller that
        // aborts on `false` with an active entity whose jobs only a restart brings back.
        scheduler.pauseJobs(GroupMatcher.jobGroupEquals(group))

        val deadline = Instant.now().plus(timeout)
        while (true) {
            val running = scheduler.currentlyExecutingJobs.filter { it.jobDetail.key.group == group }
            if (running.isEmpty()) {
                deleteAllJobsInGroup(group)
                // The pause is held against the group, not the jobs: quartz stores a trigger
                // scheduled into a paused group as paused, so what comes next would never fire.
                // The group is empty by now, so the resume starts nothing and hands the name back
                // to the next deployment of the pair, or to its destroy job.
                scheduler.resumeJobs(GroupMatcher.jobGroupEquals(group))
                return true
            }

            // Re-interrupted every round, so a run that started just before the pause is caught.
            running.forEach { runCatching { scheduler.interrupt(it.fireInstanceId) } }

            if (Instant.now().isAfter(deadline)) {
                logger.error {
                    "jobs for ${entity.logText()} still running after $timeout: ${running.joinToString {
                        it.jobDetail.key.toString()
                    }}"
                }
                scheduler.resumeJobs(GroupMatcher.jobGroupEquals(group))
                return false
            }

            Thread.sleep(DRAIN_POLL_INTERVAL_MILLIS)
        }
    }

    /**
     * Removes every job from the scheduler and waits for the runs in flight to stop, so nothing
     * this manager scheduled is still writing when the call returns.
     *
     * A scheduler that was never started stays stopped: it was configured not to run
     * (`spring.quartz.auto-startup=false`), and starting it here would set its jobs going.
     */
    fun cancelAndRemoveAllJobs(timeout: Duration = DEFAULT_DRAIN_TIMEOUT) {
        // Read before the standby below, which makes isStarted false whatever it was.
        val wasStarted = scheduler.isStarted

        scheduler.standby()
        try {
            scheduler.clear()

            val deadline = Instant.now().plus(timeout)
            while (scheduler.currentlyExecutingJobs.isNotEmpty()) {
                // Re-interrupted every round, so a run the worker pool started just after the
                // standby is caught too - the same reason stopAndDeleteAllJobsForEntity does it.
                scheduler.currentlyExecutingJobs.forEach {
                    runCatching { scheduler.interrupt(it.fireInstanceId) }
                }

                if (Instant.now().isAfter(deadline)) {
                    throw IllegalStateException(
                        "jobs still running after $timeout: ${scheduler.currentlyExecutingJobs.joinToString {
                            it.jobDetail.key.toString()
                        }}",
                    )
                }
                Thread.sleep(DRAIN_POLL_INTERVAL_MILLIS)
            }
        } finally {
            // Never leave a running scheduler in standby: nothing scheduled afterwards would
            // fire. isStarted is false in standby, so the answer comes from the value read before.
            if (wasStarted) {
                scheduler.start()
            }
        }
    }

    @PostConstruct
    fun cleanupEphemeralData() {
        // The openapi profile boots the app to dump the spec, with no database, so there is no
        // shedlock table or scheduler state to clean.
        if (environment.isOpenApiProfile()) {
            return
        }

        logger.info { "removing old shedlock locks" }
        dslContext.execute("delete from shedlock;")

        scheduler.getJobKeys(GroupMatcher.anyGroup()).forEach {
            scheduler.deleteJob(it)
        }
    }

    fun <T : Entity<ID>, ID : EntityId> scheduleOneShot(
        entity: T,
        jobClazz: Class<out Job>,
        jobData: Map<String, String> = emptyMap(),
    ) {
        afterCommitOrNow {
            val trigger =
                TriggerBuilder
                    .newTrigger()
                    .withPriority(Int.MAX_VALUE)
                    .withIdentity(triggerName(jobClazz), jobGroupName(entity))

            jobData.forEach {
                trigger.usingJobData(it.key, it.value)
            }

            scheduler.scheduleJobs(mapOf(ensureJob(jobClazz, entity) to setOf(trigger.build())), true)
        }
    }

    private fun <T : Entity<ID>, ID : EntityId> ensureJob(
        jobClazz: Class<out Job>,
        entity: T,
    ): JobDetail {
        logger.info { "scheduling ${jobClazz.name} for ${entity.logText()}" }

        val jobDetail =
            scheduler
                .getJobKeys(GroupMatcher.groupEquals(jobGroupName(entity)))
                .filter {
                    scheduler.getJobDetail(it).jobClass == jobClazz
                }.map {
                    scheduler.getJobDetail(it)
                }.firstOrNull()

        if (jobDetail != null) {
            return jobDetail
        }

        return JobBuilder
            .newJob()
            .ofType(jobClazz)
            .withIdentity(jobName(jobClazz), jobGroupName(entity))
            .usingJobData(
                JobDataMap().apply {
                    put(JOB_DATA_ENTITY_ID_KEY, entity.id.uuid.toString())
                },
            ).build()
    }

    companion object {
        private val DEFAULT_DRAIN_TIMEOUT: Duration = Duration.ofSeconds(30)

        private const val DRAIN_POLL_INTERVAL_MILLIS = 100L
    }
}
