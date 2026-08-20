package de.solidblocks.cloud.backend.jobs

import de.solidblocks.base.SolidblocksBaseConfiguration
import de.solidblocks.base.entities.Entity
import de.solidblocks.base.entities.EntityId
import de.solidblocks.base.entities.EntityName
import de.solidblocks.base.entities.EntityResourceId
import de.solidblocks.base.entities.NamedResourceEntity
import de.solidblocks.base.entities.logText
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
        deleteAllJobsFor(entity.id.uuid)
    }

    /** Deletes every job scheduled for the entity with [id]; the tenant wipe only has raw ids. */
    fun deleteAllJobsFor(id: UUID) {
        scheduler.getJobKeys(GroupMatcher.jobGroupEquals(id.toString())).forEach {
            scheduler.deleteJob(it)
        }
    }

    /**
     * Interrupts whatever is currently running for [entity] and removes its jobs from the
     * scheduler, after the current transaction commits - the caller's reason for retiring them
     * (a superseded deployment, say) is only true once it is committed.
     *
     * Deleting a job leaves a run that already started alone, which for an entity that just
     * handed its work to another one would keep reconciling state it no longer owns. The
     * interrupt is best effort: a job that does not implement [org.quartz.InterruptableJob]
     * refuses it, so a job that must not outlive its entity also guards itself
     * (see [BaseEntityJob.skip]).
     */
    fun <T : Entity<ID>, ID : EntityId> stopAndDeleteAllJobsForEntity(entity: T) {
        afterCommitOrNow {
            logger.info { "stopping and deleting all jobs for ${entity.logText()}" }

            val group = jobGroupName(entity)
            scheduler.currentlyExecutingJobs
                .filter { it.jobDetail.key.group == group }
                .forEach { runCatching { scheduler.interrupt(it.fireInstanceId) } }

            deleteAllJobsFor(entity.id.uuid)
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
            // Never leave the scheduler in standby - everything scheduled afterwards would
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
