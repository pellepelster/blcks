package de.solidblocks.cloud.controller.jobs

import de.solidblocks.base.SolidblocksJobsConfiguration
import de.solidblocks.base.entities.Entity
import de.solidblocks.base.entities.EntityId
import de.solidblocks.cloud.model.Repository
import de.solidblocks.cloud.model.status.EntityStatusValue
import de.solidblocks.cloud.model.status.HasEntityStatus
import de.solidblocks.cloud.model.status.StatusEntity
import de.solidblocks.cloud.model.status.StatusTone
import org.quartz.JobDataMap
import org.springframework.context.ApplicationContext
import java.time.Duration
import java.time.Instant
import kotlin.reflect.KClass

/**
 * A job that records a status for the entity it runs on. The status enum [S] is bound to the entity
 * by [HasEntityStatus], so a job cannot report a value the entity's reader would fail to parse.
 */
abstract class BaseEntityStatusJob<T, ID, S>(
    applicationContext: ApplicationContext,
    repository: Repository<T, ID>,
    loggerName: KClass<*>,
    /** Recorded when [entityStatus] throws; also names the enum the other defaults are taken from. */
    protected val errorStatus: S,
    /** The statuses this job runs for. An entity with no status row yet always runs. */
    private val runOnStatuses: Set<S> = errorStatus.declaringJavaClass.enumConstants.toSet(),
    /**
     * Recorded while [entityStatus] runs, for a job whose work takes long enough that the entity
     * would otherwise read its old status throughout. Null for a job that runs every few seconds,
     * because a status change writes an activity log entry.
     */
    private val runningStatus: S? = null,
) : BaseEntityJob<T, ID>(applicationContext, repository, loggerName)
    where T : Entity<ID>, T : HasEntityStatus<S>, ID : EntityId, S : Enum<S>, S : EntityStatusValue {
    private val jobsConfiguration = applicationContext.getBean(SolidblocksJobsConfiguration::class.java)

    // Fails the Spring context rather than the first fire, which used to pass silently until then.
    init {
        require(runOnStatuses.isNotEmpty()) { "'runOnStatuses' is empty, job will never run" }
        // A run that dies mid-flight leaves 'runningStatus' behind, and only another run of this
        // job clears it - excluded from the gate, that first crash wedges the entity for good.
        require(runningStatus == null || runningStatus in runOnStatuses) {
            "'runningStatus' $runningStatus is not in 'runOnStatuses', a crashed run would never be picked up again"
        }
    }

    override fun executeForEntity(
        entity: T,
        jobData: JobDataMap,
    ): Boolean {
        val latestBefore = entityStatusService.latest(entity)
        val current = latestBefore?.status
        val abandoned = latestBefore != null && isAbandoned(latestBefore)

        if (current != null && current !in runOnStatuses && !abandoned) {
            logger.debug { "not running for ${entity.logText()}, it is '$current'" }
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
                // Rethrown rather than mapped to [errorStatus]: an interrupted run is abandoned,
                // and recording an error would attribute a failure to an entity the job was stopped for.
                throw e
            } catch (e: Exception) {
                logger.error(e) { "failed to execute job for ${entity.logText()}" }
                errorStatus
            }

        // Read again, because the work can take minutes. An entity that moved to a status this job
        // does not run on belongs to whoever moved it, and writing this run's result would undo the
        // move. It cannot trip on this job's own [runningStatus], which init requires in the gate.
        //
        // The abandoned status this run picked up is still the newest row for a job that records no
        // running status of its own, so it is excluded here too - a run must not discard its own
        // result over the row it was started to replace.
        val latestAfter = entityStatusService.latest(entity)
        val latest = latestAfter?.status
        if (latest != null && latest !in runOnStatuses && !isAbandoned(latestAfter)) {
            logger.info { "discarding '$status' for ${entity.logText()}, it moved to '$latest' while the job ran" }
            // Including the follow-up the run handed over - a diff that is not recorded must not
            // schedule the apply it would have asked for.
            dropAfterUnlock()
            return true
        }

        if (current != status) {
            onStatusChange(entity, current, status, jobData)
        }

        entityStatusService.updateStatus(entity, status)

        return !status.isError
    }

    /**
     * Whether [status] is what a run that never finished left behind: a working tone older than the
     * lock such a run holds.
     *
     * This is the gate that keeps a durable status honest. `runningStatus` is recorded while a run
     * works, and the one-shot apply jobs are the ones that record it. Quartz state does not survive
     * a restart and a diff job excludes the working status by construction, so a controller killed
     * mid-apply would leave its entity at `working` with nothing left to run on it. `entity_status`
     * used to be wiped on boot, which cleared that; now the run itself is judged instead, which also
     * covers a run abandoned without a restart.
     *
     * [SolidblocksJobsConfiguration.lockDuration] is the threshold, because it has to outlast the
     * longest run it guards: past it shedlock would already let a second run take the work, so no
     * live run stands behind a row that old.
     */
    private fun isAbandoned(status: StatusEntity<S>): Boolean =
        status.status.tone == StatusTone.working &&
            Duration.between(status.timestamp, Instant.now()) > jobsConfiguration.lockDuration

    /**
     * [currentStatus] is what the entity read before this run started, null when it had no status
     * row. Passed in rather than read again, because [runningStatus] has replaced it by now.
     */
    abstract fun entityStatus(
        entity: T,
        currentStatus: S?,
        jobData: JobDataMap,
    ): S

    /** [oldStatus] is null when the entity had no status row yet. */
    open fun onStatusChange(
        entity: T,
        oldStatus: S?,
        newStatus: S,
        jobData: JobDataMap,
    ) {
    }
}
