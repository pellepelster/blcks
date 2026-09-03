package de.solidblocks.cloud.controller.jobs

import de.solidblocks.base.entities.Entity
import de.solidblocks.base.entities.EntityId
import de.solidblocks.base.entities.EntityResourceId
import de.solidblocks.base.entities.ResourceEntity
import de.solidblocks.cloud.backend.Constants.JOB_DATA_ENTITY_ID_KEY
import de.solidblocks.cloud.backend.Constants.jobGroupName
import de.solidblocks.cloud.backend.Constants.jobName
import de.solidblocks.cloud.backend.Constants.triggerName
import de.solidblocks.cloud.model.status.EntityStatusValue
import de.solidblocks.cloud.model.status.HasEntityStatus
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
                    // Must not throw: the transaction is already committed, and an exception here
                    // would surface to the caller as a failure of an operation that succeeded
                    // (e.g. triggering registration compensation against a committed tenant).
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
     * Re-creates the recurring jobs of everything that already exists, for a service to call from
     * `@PostConstruct`. Quartz keeps its jobs in memory, so entities created before the last
     * restart would otherwise never be scheduled again.
     *
     * Skipped under the openapi profile, which boots the app purely to dump the spec and has no
     * database to list [entities] from - the check every caller used to repeat.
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

    fun <T : Entity<ID>, ID : EntityId> createAndScheduleJob(
        entity: T,
        jobClazz: Class<out BaseEntityJob<T, ID>>,
        interval: Int,
    ) {
        logger.info { "scheduling ${jobClazz.name} for ${entity.logText()}" }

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
     * Points the repeating trigger of [jobClazz] for [entity] at a new [interval],
     * with the next fire one new interval away. A no-op when there is no such
     * trigger or it already runs at that cadence, so callers can invoke this after
     * every run without resetting the fire time.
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
     * Matched on the entity id every job carries in its data rather than on the group: a
     * deployment's group is named after its service and environment (see [jobGroupName]), so a
     * lookup by group would leave a purged deployment's jobs firing until the next restart.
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
     * Removes every job of [entity] from the scheduler and waits for the runs still in flight to
     * stop, returning whether the group was empty within [timeout]. A `false` means a run outlived
     * the call and is still reconciling state the entity no longer owns.
     *
     * Pausing a job only stops future fires, so the runs already started are interrupted through
     * [org.quartz.InterruptableJob], which every [BaseEntityJob] implements. Interruption is
     * cooperative: a job stops at its next [BaseEntityJob.checkInterrupted], so how promptly it
     * drains is a property of where those checks sit, not of this method.
     *
     * Runs synchronously rather than after the current transaction commits: the drain is what
     * makes the jobs gone, so the answer has to be available to the caller now. This is also why
     * jobs no longer guard themselves against outliving their entity - a stopped job cannot race
     * with the commit that retired it.
     *
     * Must not be called from inside a job of [entity]'s own group: the drain would be waiting for
     * its own caller and could only time out.
     */
    fun <T : Entity<ID>, ID : EntityId> stopAndDeleteAllJobsForEntity(
        entity: T,
        timeout: Duration = DEFAULT_DRAIN_TIMEOUT,
    ): Boolean {
        logger.info { "stopping and deleting all jobs for ${entity.logText()}" }

        val group = jobGroupName(entity)

        // Paused rather than deleted while the drain runs: nothing fires into the group while it
        // empties, but a timed-out drain can hand the group back untouched. Deleting up front
        // could not - a caller that aborts on `false` (a supersede that rolls back) would leave a
        // still-active entity without its jobs, and nothing but a restart would bring them back.
        scheduler.pauseJobs(GroupMatcher.jobGroupEquals(group))

        val deadline = Instant.now().plus(timeout)
        while (true) {
            val running = scheduler.currentlyExecutingJobs.filter { it.jobDetail.key.group == group }
            if (running.isEmpty()) {
                deleteAllJobsInGroup(group)
                return true
            }

            // Re-interrupted every round so a run that started just before the pause is still
            // caught; setting the flag again on an already interrupted run costs nothing.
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
     * A scheduler that was never started is left stopped: it is one that was configured not to run
     * (`spring.quartz.auto-startup=false`), and starting it here would set its jobs going instead.
     */
    fun cancelAndRemoveAllJobs(timeout: Duration = DEFAULT_DRAIN_TIMEOUT) {
        // Read before the standby below, which makes isStarted false whatever it was.
        val wasStarted = scheduler.isStarted

        scheduler.standby()
        try {
            scheduler.clear()

            scheduler.currentlyExecutingJobs.forEach {
                runCatching { scheduler.interrupt(it.fireInstanceId) }
            }

            val deadline = Instant.now().plus(timeout)
            while (scheduler.currentlyExecutingJobs.isNotEmpty()) {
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
            // Never leave a running scheduler in standby - everything scheduled afterwards would
            // silently never fire. isStarted is false while in standby, so the answer has to come
            // from the value read before it.
            if (wasStarted) {
                scheduler.start()
            }
        }
    }

    @PostConstruct
    fun cleanupEphemeralData() {
        // The openapi profile boots the app purely to dump the OpenAPI spec, with no
        // database/Liquibase, so there is no shedlock table or scheduler state to clean.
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

    fun <T, ID, RESOURCE, S> createAndScheduleDiffJob(
        entity: T,
        jobClazz: Class<out BaseResourceGroupDiffJob<T, ID, RESOURCE, S>>,
        interval: Int,
    ) where T : ResourceEntity<ID, RESOURCE>,
            T : HasEntityStatus<S>,
            ID : EntityId,
            RESOURCE : EntityResourceId,
            S : Enum<S>,
            S : EntityStatusValue {
        logger.info { "scheduling ${jobClazz.name} for ${entity.logText()}" }

        afterCommitOrNow {
            val trigger =
                TriggerBuilder
                    .newTrigger()
                    .withIdentity(jobName(jobClazz), jobGroupName(entity))
                    .withSchedule(simpleSchedule().repeatForever().withIntervalInSeconds(interval))

            scheduler.scheduleJobs(mapOf(ensureJob(jobClazz, entity) to setOf(trigger.build())), true)
        }
    }

    companion object {
        private val DEFAULT_DRAIN_TIMEOUT: Duration = Duration.ofSeconds(30)

        private const val DRAIN_POLL_INTERVAL_MILLIS = 100L
    }
}
