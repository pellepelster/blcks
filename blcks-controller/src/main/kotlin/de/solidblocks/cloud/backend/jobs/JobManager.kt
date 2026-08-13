package de.solidblocks.cloud.backend.jobs

import de.solidblocks.base.SolidblocksBaseConfiguration
import de.solidblocks.cloud.backend.Constants.JOB_DATA_ENTITY_ID_KEY
import de.solidblocks.cloud.backend.Constants.JOB_DATA_FIRST_RUN_KEY
import de.solidblocks.cloud.backend.Constants.jobGroupName
import de.solidblocks.cloud.backend.Constants.jobName
import de.solidblocks.cloud.backend.Constants.triggerName
import de.solidblocks.cloud.model.entities.Entity
import de.solidblocks.cloud.model.entities.EntityId
import de.solidblocks.cloud.model.entities.EntityName
import de.solidblocks.cloud.model.entities.EntityResourceId
import de.solidblocks.cloud.model.entities.NamedResourceEntity
import de.solidblocks.cloud.model.entities.logText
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
    private val baseConfiguration: SolidblocksBaseConfiguration,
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

    /*
    fun <T : Entity<ID>, ID : EntityId> createAndScheduleDiffJob(
        entity: T,
        jobClazz: Class<out BaseResourceGroupDiffJob<T, ID>>
    ) {
        val trigger =
            TriggerBuilder.newTrigger()
                .startAt(initialDelay)
                .withIdentity(jobName(jobClazz), jobGroupName(entity))
                .withSchedule(
                    simpleSchedule().repeatForever().withIntervalInSeconds(baseConfiguration.diffCheckInterval)
                )

        scheduler.scheduleJobs(mapOf(ensureJob(jobClazz, entity) to setOf(trigger.build())), true)
    }*/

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
        deleteAllJobsFor(entity.id.uuid)
    }

    /** Deletes every job scheduled for the entity with [id]; the tenant wipe only has raw ids. */
    fun deleteAllJobsFor(id: UUID) {
        scheduler.getJobKeys(GroupMatcher.jobGroupEquals(id.toString())).forEach {
            scheduler.deleteJob(it)
        }
    }

    fun cancelAndRemoveAllJobs(timeout: Duration = Duration.ofSeconds(30)) {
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
                Thread.sleep(100)
            }
        } finally {
            // Never leave the scheduler in standby — everything scheduled afterwards would
            // silently never fire. isStarted is false while in standby, so it cannot be used
            // to decide whether to restart.
            scheduler.start()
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
        firstRun: Boolean = false,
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

            if (firstRun) {
                trigger.usingJobData(JOB_DATA_FIRST_RUN_KEY, true.toString())
            }

            scheduler.scheduleJobs(mapOf(ensureJob(jobClazz, entity) to setOf(trigger.build())), true)
        }
    }

    fun <T : Entity<ID>, ID : EntityId> scheduleJob(
        entity: T,
        jobClazz: Class<out Job>,
        interval: Int = 10,
    ) {
        logger.info { "scheduling ${jobClazz.name} for ${entity.logText()}" }

        afterCommitOrNow {
            val trigger =
                TriggerBuilder
                    .newTrigger()
                    .withSchedule(simpleSchedule().repeatForever().withIntervalInSeconds(interval))
                    .withIdentity(triggerName(jobClazz), jobGroupName(entity))
                    .startNow()
            scheduler.scheduleJobs(mapOf(ensureJob(jobClazz, entity) to setOf(trigger.build())), true)
        }
    }

    private fun <T : Entity<ID>, ID : EntityId> ensureJob(
        jobClazz: Class<out Job>,
        entity: T,
        jobData: Map<String, String> = emptyMap(),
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
                    putAll(jobData)
                    put(JOB_DATA_ENTITY_ID_KEY, entity.id.uuid.toString())
                },
            ).build()
    }

    fun <T, ID, NAME, RESOURCE, S> createAndScheduleDiffJob(
        entity: T,
        jobClazz: Class<out BaseResourceGroupDiffJob<T, ID, NAME, RESOURCE, S>>,
    ) where T : NamedResourceEntity<ID, RESOURCE, NAME>,
            T : HasEntityStatus<S>,
            ID : EntityId,
            NAME : EntityName,
            RESOURCE : EntityResourceId,
            S : Enum<S>,
            S : EntityStatusValue {
        logger.info { "scheduling ${jobClazz.name} for ${entity.logText()}" }

        afterCommitOrNow {
            val trigger =
                TriggerBuilder
                    .newTrigger()
                    .withIdentity(jobName(jobClazz), jobGroupName(entity))
                    .withSchedule(
                        simpleSchedule().repeatForever().withIntervalInSeconds(baseConfiguration.diffCheckInterval),
                    )

            scheduler.scheduleJobs(mapOf(ensureJob(jobClazz, entity) to setOf(trigger.build())), true)
        }
    }
}

fun JobDataMap.isFirstRun() = this[JOB_DATA_FIRST_RUN_KEY] == true.toString()
