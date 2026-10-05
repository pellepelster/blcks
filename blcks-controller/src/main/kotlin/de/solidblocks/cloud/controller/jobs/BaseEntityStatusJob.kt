package de.solidblocks.cloud.controller.jobs

import de.solidblocks.base.SolidblocksJobsConfiguration
import de.solidblocks.base.entities.Entity
import de.solidblocks.base.entities.EntityId
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.model.Repository
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.status.EntityStatusValue
import de.solidblocks.cloud.model.status.HasEntityStatus
import de.solidblocks.cloud.model.status.StatusEntity
import de.solidblocks.cloud.model.status.StatusTone
import org.quartz.JobDataMap
import org.springframework.context.ApplicationContext
import java.time.Duration
import java.time.Instant
import kotlin.reflect.KClass

abstract class BaseEntityStatusJob<T, ID, S>(
    applicationContext: ApplicationContext,
    repository: Repository<T, ID>,
    loggerName: KClass<*>,
    protected val errorStatus: S,
    private val runOnStatuses: Set<S> = errorStatus.declaringJavaClass.enumConstants.toSet(),
    private val runningStatus: S? = null,
    private val waitingStatus: S? = null,
) : BaseEntityJob<T, ID>(applicationContext, repository, loggerName)
    where T : Entity<ID>, T : HasEntityStatus<S>, ID : EntityId, S : Enum<S>, S : EntityStatusValue {
    private val jobsConfiguration = applicationContext.getBean(SolidblocksJobsConfiguration::class.java)

    private val activityLogService = applicationContext.getBean(ActivityLogService::class.java)

    init {
        require(runOnStatuses.isNotEmpty()) { "'runOnStatuses' is empty, job will never run" }
        require(runningStatus == null || runningStatus in runOnStatuses) {
            "'runningStatus' $runningStatus is not in 'runOnStatuses', a crashed run would never be picked up again"
        }
        require(waitingStatus == null || waitingStatus in runOnStatuses) {
            "'waitingStatus' $waitingStatus is not in 'runOnStatuses', a waiting entity would never be picked up again"
        }
    }

    override fun onParentNotReady(
        entity: T,
        reason: String,
    ) {
        val waiting = waitingStatus ?: return

        val current = entityStatusService.latest(entity)?.status
        if (current == waiting || current?.tone == StatusTone.working) {
            return
        }

        entityStatusService.updateStatus(entity, waiting)
        activityLogService.log(entity, ActivityLogSeverity.info, "${entity.logText()} $reason")
    }

    override fun executeForEntity(
        entity: T,
        jobData: JobDataMap,
    ): Boolean {
        val latestBefore = entityStatusService.latest(entity)
        val current = latestBefore?.status
        val abandoned = latestBefore != null && isAbandoned(latestBefore)

        if (current != null && current !in runOnStatuses && !abandoned) {
            logger.info { "not running for ${entity.logText()}, it is '$current'" }
            return true
        }

        if (abandoned) {
            logger.info { "picking up ${entity.logText()}, left at '$current' by a run that never finished" }
        }

        checkInterrupted("status")

        if (runningStatus != null) {
            entityStatusService.updateStatus(entity, runningStatus)
        }

        val status =
            try {
                entityStatus(entity, current, jobData)
            } catch (e: JobInterruptedException) {
                throw e
            } catch (e: Exception) {
                logger.error(e) { "failed to execute job for ${entity.logText()}" }
                errorStatus
            }

        val latestAfter = entityStatusService.latest(entity)
        val latest = latestAfter?.status
        if (latest != null && latest !in runOnStatuses && !isAbandoned(latestAfter)) {
            logger.info { "discarding '$status' for ${entity.logText()}, it moved to '$latest' while the job ran" }
            dropAfterUnlock()
            return true
        }

        if (current != status) {
            onStatusChange(entity, current, status, jobData)
        }

        entityStatusService.updateStatus(entity, status)

        return !status.isError
    }

    private fun isAbandoned(status: StatusEntity<S>): Boolean =
        status.status.tone == StatusTone.working &&
            Duration.between(status.timestamp, Instant.now()) > jobsConfiguration.lockDuration

    abstract fun entityStatus(
        entity: T,
        currentStatus: S?,
        jobData: JobDataMap,
    ): S

    open fun onStatusChange(
        entity: T,
        oldStatus: S?,
        newStatus: S,
        jobData: JobDataMap,
    ) {
    }
}
