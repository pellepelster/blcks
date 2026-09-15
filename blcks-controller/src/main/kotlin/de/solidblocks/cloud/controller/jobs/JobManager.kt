package de.solidblocks.cloud.controller.jobs

import de.solidblocks.base.SolidblocksJobsConfiguration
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
    private val jobsConfiguration: SolidblocksJobsConfiguration,
) {
    private val logger = KotlinLogging.logger {}

    /**
     * Runs [block] once the transaction of the caller commits, or at once when there is none to
     * wait for.
     *
     * Both flags are read, and they are not the same question. A transaction can be active while
     * its synchronizations are already gone: that is where an `afterCompletion` callback runs,
     * after spring took the synchronizations away and before it clears the transaction itself.
     * There is no commit left to wait for there, and registering another synchronization throws
     * "Transaction synchronization is not active", so the block runs at once instead. That is what
     * lets a rollback compensation schedule jobs - see `DeploymentService.create`.
     */
    private fun afterCommitOrNow(block: () -> Unit) {
        if (TransactionSynchronizationManager.isActualTransactionActive() &&
            TransactionSynchronizationManager.isSynchronizationActive()
        ) {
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
     *
     * The first fire is moved by a phase of this job's own, so the recurring jobs of all entities
     * do not run together; see [jitterMillis]. A caller that needs work done now schedules a
     * one-shot with [scheduleOneShot], which carries no phase.
     *
     * A trigger that is already there is left alone, fire time and cadence both. The phase moves
     * the first fire away from *now*, so rebuilding the trigger would move it away from the new
     * now: the job would come due a little later every time it was scheduled again, and an entity
     * whose jobs are rebuilt more often than its interval would never come due at all. Only the
     * offset is stable by itself (see [jitterMillis]), not the instant it is measured from.
     *
     * A trigger whose interval is to change goes through [rescheduleJob], which is the one place
     * that moves an existing fire on purpose.
     */
    fun <T : Entity<ID>, ID : EntityId> createAndScheduleJob(
        entity: T,
        jobClazz: Class<out BaseEntityJob<T, ID>>,
        interval: Int,
    ) {
        afterCommitOrNow {
            val triggerKey = TriggerKey.triggerKey(jobName(jobClazz), jobGroupName(entity))
            if (scheduler.checkExists(triggerKey)) {
                return@afterCommitOrNow
            }

            val trigger =
                TriggerBuilder
                    .newTrigger()
                    .withIdentity(triggerKey)
                    .startAt(Date.from(Instant.now().plusMillis(jitterMillis(entity, jobClazz, interval))))
                    .withSchedule(repeatingSchedule(interval))

            scheduler.scheduleJobs(mapOf(ensureJob(jobClazz, entity) to setOf(trigger.build())), true)
        }
    }

    /**
     * The repeating schedule every recurring trigger of this manager is built from.
     *
     * A fire missed while the worker threads are busy is dropped, and the trigger continues at its
     * own cadence. The default policy fires the missed run as soon as a thread is free. Every
     * trigger that waited would then fire together, and the stall would undo the phase that
     * [jitterMillis] gives them.
     */
    private fun repeatingSchedule(interval: Int) =
        simpleSchedule()
            .repeatForever()
            .withIntervalInSeconds(interval)
            .withMisfireHandlingInstructionNextWithRemainingCount()

    /**
     * How far into the interval this job of this entity fires, from
     * [SolidblocksJobsConfiguration.jitterMillis].
     *
     * The seed is the entity id and the job name: an entity's diff job and its health check job
     * share an interval and are scheduled one after the other, so a seed of the entity alone would
     * leave the two on the same tick. The id is used rather than the group, which a deployment
     * shares with the ones it supersedes (see [jobGroupName]).
     */
    private fun jitterMillis(
        entity: Entity<*>,
        jobClazz: Class<out Job>,
        interval: Int,
    ) = jobsConfiguration.jitterMillis("${entity.id.uuid}-${jobName(jobClazz)}", interval)

    /**
     * Schedules [jobClazz] for [entity] on a repeating [interval] and runs it once now.
     *
     * For the paths a user waits on - an entity that was just created, a delete request that hands
     * the entity to its destroy job - where the phase [createAndScheduleJob] gives the recurring
     * trigger would hold the first run back by a part of the interval. Rebuilding the jobs of the
     * entities that already exist uses [createAndScheduleJob] instead, because spreading those
     * first fires is the point.
     */
    fun <T : Entity<ID>, ID : EntityId> createAndScheduleJobNow(
        entity: T,
        jobClazz: Class<out BaseEntityJob<T, ID>>,
        interval: Int,
    ) {
        createAndScheduleJob(entity, jobClazz, interval)
        scheduleOneShot(entity, jobClazz)
    }

    /**
     * Points the repeating trigger of [jobClazz] for [entity] at a new [interval], with the next
     * fire one interval and this job's phase away. A no-op when there is no such trigger or it
     * already runs at that cadence, so a caller may invoke it after every run.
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
                .startAt(
                    Date.from(
                        Instant.now().plusSeconds(interval.toLong()).plusMillis(jitterMillis(entity, jobClazz, interval)),
                    ),
                ).withSchedule(repeatingSchedule(interval))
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

    /**
     * Runs [jobClazz] for [entity] once, as soon as a worker thread is free. Carries the highest
     * priority and no phase, so it is what a caller uses to have work done now rather than at the
     * next fire of the recurring job; see [createAndScheduleJob].
     */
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

    /**
     * The job of [entity] that runs [jobClazz], or a new one when it has none.
     *
     * A key the group listing answered with is not certainly still there: the listing and the read
     * of the detail are two calls, and [stopAndDeleteAllJobsForEntity] and [deleteAllJobsFor]
     * delete between them, from another thread and without waiting for this one. Quartz answers
     * null for a key it no longer has, so a key that went is dropped and the job is built anew -
     * which is what a group that is now empty has to give back. The same reason [deleteAllJobsFor]
     * reads its details with a safe call.
     */
    private fun <T : Entity<ID>, ID : EntityId> ensureJob(
        jobClazz: Class<out Job>,
        entity: T,
    ): JobDetail {
        logger.info { "scheduling ${jobClazz.name} for ${entity.logText()}" }

        val jobDetail =
            scheduler
                .getJobKeys(GroupMatcher.groupEquals(jobGroupName(entity)))
                .mapNotNull { scheduler.getJobDetail(it) }
                .firstOrNull { it.jobClass == jobClazz }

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
