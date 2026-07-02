package de.solidblocks.cloud.backend.jobs

import de.solidblocks.cloud.backend.Constants.JOB_DATA_ENTITY_ID_KEY
import de.solidblocks.cloud.backend.Constants.JOB_DATA_FIRST_RUN_KEY
import de.solidblocks.cloud.backend.Constants.jobGroupName
import de.solidblocks.cloud.backend.Constants.jobName
import de.solidblocks.cloud.backend.Constants.triggerName
import de.solidblocks.cloud.backend.utils.isOpenApiProfile
import de.solidblocks.cloud.model.config.SolidblocksCoreConfiguration
import de.solidblocks.cloud.model.entities.Entity
import de.solidblocks.cloud.model.entities.EntityId
import de.solidblocks.cloud.model.entities.logText
import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.annotation.PostConstruct
import org.jooq.DSLContext
import org.quartz.Job
import org.quartz.JobBuilder
import org.quartz.JobDataMap
import org.quartz.JobDetail
import org.quartz.Scheduler
import org.quartz.SimpleScheduleBuilder.simpleSchedule
import org.quartz.TriggerBuilder
import org.quartz.impl.matchers.GroupMatcher
import org.springframework.core.env.Environment
import org.springframework.stereotype.Component
import java.time.Instant
import java.util.Date

@Component
class JobManager(
    val scheduler: Scheduler,
    val dslContext: DSLContext,
    private val baseConfiguration: SolidblocksCoreConfiguration,
    private val environment: Environment,
) {
    private val logger = KotlinLogging.logger {}

    private val initialDelay = Date.from(Instant.now().plusSeconds(5))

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
        logger.info { "creating job '${jobClazz.name}' for entity '${entity.logText()}' with interval $interval" }
        val trigger =
            TriggerBuilder
                .newTrigger()
                .startAt(initialDelay)
                .withIdentity(jobName(jobClazz), jobGroupName(entity))
                .withSchedule(simpleSchedule().repeatForever().withIntervalInSeconds(interval))

        scheduler.scheduleJobs(mapOf(ensureJob(jobClazz, entity) to setOf(trigger.build())), true)
    }

    fun <T : Entity<ID>, ID : EntityId> deleteAllJobsForEntity(entity: T) {
        scheduler.getJobKeys(GroupMatcher.jobGroupEquals(jobGroupName(entity))).forEach {
            scheduler.deleteJob(it)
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
        initialDelay: Long = 2,
        jobData: Map<String, String> = emptyMap(),
        firstRun: Boolean = false,
    ) {
        val trigger =
            TriggerBuilder
                .newTrigger()
                .startAt(Date.from(Instant.now().plusSeconds(initialDelay)))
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

    fun <T : Entity<ID>, ID : EntityId> scheduleJob(
        entity: T,
        jobClazz: Class<out Job>,
        interval: Int = 10,
    ) {
        val trigger =
            TriggerBuilder
                .newTrigger()
                .startAt(initialDelay)
                .withSchedule(simpleSchedule().repeatForever().withIntervalInSeconds(interval))
                .withIdentity(triggerName(jobClazz), jobGroupName(entity))
                .startNow()
        scheduler.scheduleJobs(mapOf(ensureJob(jobClazz, entity) to setOf(trigger.build())), true)
    }

    private fun <T : Entity<ID>, ID : EntityId> ensureJob(
        jobClazz: Class<out Job>,
        entity: T,
        jobData: Map<String, String> = emptyMap(),
    ): JobDetail {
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
}

fun JobDataMap.isFirstRun() = this[JOB_DATA_FIRST_RUN_KEY] == true.toString()
