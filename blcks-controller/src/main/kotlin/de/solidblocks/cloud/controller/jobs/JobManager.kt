package de.solidblocks.cloud.controller.jobs

import de.solidblocks.base.SolidblocksJobsConfiguration
import de.solidblocks.base.entities.Entity
import de.solidblocks.base.entities.EntityId
import de.solidblocks.cloud.backend.Constants.JOB_DATA_ENTITY_ID_KEY
import de.solidblocks.cloud.backend.Constants.jobGroupName
import de.solidblocks.cloud.backend.Constants.jobName
import de.solidblocks.cloud.backend.Constants.triggerName
import de.solidblocks.cloud.controller.utils.afterCommitOrNow
import de.solidblocks.core.utils.isOpenApiProfile
import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.annotation.PostConstruct
import org.jooq.DSLContext
import org.quartz.Job
import org.quartz.JobBuilder
import org.quartz.JobDataMap
import org.quartz.JobDetail
import org.quartz.JobKey
import org.quartz.Scheduler
import org.quartz.SimpleScheduleBuilder.simpleSchedule
import org.quartz.SimpleTrigger
import org.quartz.TriggerBuilder
import org.quartz.TriggerKey
import org.quartz.impl.matchers.GroupMatcher
import org.springframework.core.env.Environment
import org.springframework.stereotype.Component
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
        afterCommitOrNow("scheduling the ${jobName(jobClazz)} of ${entity.logText()}") {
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

    private fun repeatingSchedule(interval: Int) =
        simpleSchedule()
            .repeatForever()
            .withIntervalInSeconds(interval)
            .withMisfireHandlingInstructionNextWithRemainingCount()

    private fun jitterMillis(
        entity: Entity<*>,
        jobClazz: Class<out Job>,
        interval: Int,
    ) = jobsConfiguration.jitterMillis("${entity.id.uuid}-${jobName(jobClazz)}", interval)

    fun <T : Entity<ID>, ID : EntityId> createAndScheduleJobNow(
        entity: T,
        jobClazz: Class<out BaseEntityJob<T, ID>>,
        interval: Int,
    ) {
        createAndScheduleJob(entity, jobClazz, interval)
        scheduleOneShot(entity, jobClazz)
    }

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

    fun <T : Entity<ID>, ID : EntityId> deleteJob(
        entity: T,
        jobClazz: Class<out BaseEntityJob<T, ID>>,
    ) {
        afterCommitOrNow("deleting the ${jobName(jobClazz)} of ${entity.logText()}") {
            scheduler.deleteJob(JobKey.jobKey(jobName(jobClazz), jobGroupName(entity)))
        }
    }

    fun <T : Entity<ID>, ID : EntityId> deleteAllJobsForEntity(entity: T) {
        deleteAllJobsInGroup(jobGroupName(entity))
    }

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

    fun <T : Entity<ID>, ID : EntityId> stopAndDeleteAllJobsForEntity(
        entity: T,
        timeout: Duration = DEFAULT_DRAIN_TIMEOUT,
    ): Boolean {
        logger.info { "stopping and deleting all jobs for ${entity.logText()}" }

        val group = jobGroupName(entity)

        scheduler.pauseJobs(GroupMatcher.jobGroupEquals(group))

        val deadline = Instant.now().plus(timeout)
        while (true) {
            val running = scheduler.currentlyExecutingJobs.filter { it.jobDetail.key.group == group }
            if (running.isEmpty()) {
                deleteAllJobsInGroup(group)
                scheduler.resumeJobs(GroupMatcher.jobGroupEquals(group))
                return true
            }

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

    fun cancelAndRemoveAllJobs(timeout: Duration = DEFAULT_DRAIN_TIMEOUT) {
        val wasStarted = scheduler.isStarted

        scheduler.standby()
        try {
            scheduler.clear()

            val deadline = Instant.now().plus(timeout)
            while (scheduler.currentlyExecutingJobs.isNotEmpty()) {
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
            if (wasStarted) {
                scheduler.start()
            }
        }
    }

    @PostConstruct
    fun cleanupEphemeralData() {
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
        afterCommitOrNow("asking for the ${jobName(jobClazz)} of ${entity.logText()} now") {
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
