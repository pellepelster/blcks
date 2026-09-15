package de.solidblocks.cloud.controller.jobs

import de.solidblocks.base.SolidblocksJobsConfiguration
import de.solidblocks.base.entities.DeletableEntity
import de.solidblocks.base.entities.Entity
import de.solidblocks.base.entities.EntityId
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.backend.Constants.JOB_DATA_ENTITY_ID_KEY
import de.solidblocks.cloud.backend.Constants.defaultLockConfig
import de.solidblocks.cloud.backend.health.EntityHealthService
import de.solidblocks.cloud.backend.status.EntityStatusService
import de.solidblocks.cloud.model.Repository
import de.solidblocks.cloud.model.references.NamedResourceEntityReference
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.status.EntityStatusValue
import de.solidblocks.cloud.model.status.ParentStatusReference
import io.github.oshai.kotlinlogging.KotlinLogging
import net.javacrumbs.shedlock.core.LockingTaskExecutor
import org.quartz.InterruptableJob
import org.quartz.Job
import org.quartz.JobDataMap
import org.quartz.JobExecutionContext
import org.springframework.context.ApplicationContext
import java.util.UUID
import kotlin.reflect.KClass

abstract class BaseEntityJob<T : Entity<ID>, ID : EntityId>(
    val applicationContext: ApplicationContext,
    val repository: Repository<T, ID>,
    loggerName: KClass<*>,
) : Job,
    InterruptableJob {
    val logger = KotlinLogging.logger(loggerName.qualifiedName.toString())

    /**
     * Volatile, because the scheduler thread sets it while the job runs on a worker thread. The job
     * factory builds one instance per fire, so the flag is scoped to this run.
     */
    @Volatile
    private var interrupted = false

    /** Whether the scheduler asked this run to stop; see [checkInterrupted] for the throwing form. */
    protected val isInterrupted: Boolean get() = interrupted

    /** What the locked run handed back to be done once the lock is gone; see [afterUnlock]. */
    private val afterUnlock = mutableListOf<() -> Unit>()

    /**
     * Quartz delivers this only to an [InterruptableJob], and only sets a flag. Stopping is
     * cooperative, so long work calls [checkInterrupted] where the next run can pick up.
     */
    override fun interrupt() {
        logger.info { "interrupt requested for ${javaClass.simpleName}" }
        interrupted = true
    }

    /** Abandons the run via [JobInterruptedException] once the scheduler asked it to stop. */
    protected fun checkInterrupted(step: String) {
        if (interrupted) {
            throw JobInterruptedException("job ${javaClass.simpleName} interrupted before '$step'")
        }
    }

    protected val entityStatusService = applicationContext.getBean(EntityStatusService::class.java)

    private val entityHealthService = applicationContext.getBean(EntityHealthService::class.java)

    private val executor = applicationContext.getBean(LockingTaskExecutor::class.java)

    private val jobsConfiguration = applicationContext.getBean(SolidblocksJobsConfiguration::class.java)

    val jobManager = applicationContext.getBean(JobManager::class.java)

    override fun execute(context: JobExecutionContext) {
        if (interrupted) {
            return
        }

        val id = entityId(UUID.fromString(context.jobDetail.jobDataMap.getString(JOB_DATA_ENTITY_ID_KEY)))

        val entity = repository.get(id, adminPermissions())
        if (entity == null) {
            // A row is never brought back, so the job would repeat this on every fire until the
            // next restart. Removing itself keeps a deletion that missed a job out of the log.
            logger.warn {
                "entity with id '${id.uuid}' not found in repository '${repository::class.java.simpleName}', removing its job"
            }
            context.scheduler.deleteJob(context.jobDetail.key)
            return
        }

        if (isDone(entity)) {
            // The entity is there, but this job no longer reconciles it. A stop that missed a job
            // would fire it until the next restart, so removing itself is the backstop.
            logger.info { "${javaClass.simpleName} is done with ${entity.logText()}, removing its job" }
            context.scheduler.deleteJob(context.jobDetail.key)
            return
        }

        skipReason(entity)?.let { reason ->
            logger.info { "skipping this fire for ${entity.logText()}: $reason" }
            return
        }

        logger.info { "starting job for ${entity.logText()}" }

        val parent = parentEntity(entity)

        if (parent != null) {
            val reference = parent.reference
            // The parent's status enum is only known at runtime, so the reference carries it and
            // resolves the stored name itself; the gate only needs the tone.
            val status = entityStatusService.latestRaw(reference.id)?.status?.let { parent.statusOf(it) }

            if (parentStatusSkipsRun(status, reference, entity)) return

            if (!parentHealthAllowsRun(entity, reference)) {
                onParentNotReady(entity, "waits for ${reference.logText()} to become healthy")
                return
            }
        }

        val result =
            executor.executeWithLock(
                LockingTaskExecutor.TaskWithResult {
                    try {
                        checkInterrupted("execute")
                        if (executeForEntity(entity, context.mergedJobDataMap)) {
                            logger.debug { "entity job finished for ${entity.logText()}" }
                            true
                        } else {
                            logger.error { "entity job failed for ${entity.logText()}" }
                            false
                        }
                    } catch (e: JobInterruptedException) {
                        // Not a failure: the job was stopped mid-run, so the run is abandoned
                        // without a status of its own.
                        logger.info { "entity job interrupted for ${entity.logText()}: ${e.message}" }
                        true
                    } catch (e: Exception) {
                        logger.error(e) { "entity job failed with exception for ${entity.logText()}" }
                        false
                    }
                },
                defaultLockConfig(lockName(entity), jobsConfiguration.lockDuration),
            )

        if (!result.wasExecuted()) {
            logger.info { "skipped execution for ${entity.logText()} because it was locked" }
        }

        // Only after the lock is gone: a follow-up job shares this lock name and quartz fires it
        // at once, so one scheduled inside the locked run would be skipped and repeated.
        val deferred = afterUnlock.toList()
        afterUnlock.clear()
        deferred.forEach { it() }
    }

    /**
     * Called for each fire the parent gate above lets go, with [reason] naming the parent and what
     * about it is not ready yet. Nothing by default: the gate logs either way, and an entity whose
     * status vocabulary has no word for the wait must not be given one.
     *
     * [BaseEntityStatusJob] records a status here for a job that was handed one, so a blocked
     * entity says so rather than keeping the status from before the wait.
     */
    open fun onParentNotReady(
        entity: T,
        reason: String,
    ) {
    }

    /** Runs [action] once this run's lock is released. One instance per fire, so no locking. */
    protected fun afterUnlock(action: () -> Unit) {
        afterUnlock.add(action)
    }

    /** Drops what [afterUnlock] collected, for a run whose result is thrown away. */
    protected fun dropAfterUnlock() {
        afterUnlock.clear()
    }

    /**
     * Whether the parent's health lets this run start. A job that changes the entity needs a parent
     * healthy now; [BaseHealthCheckJob] relaxes that to healthy at least once. Logs its reason.
     */
    open fun parentHealthAllowsRun(
        entity: T,
        parent: NamedResourceEntityReference<*, *, *>,
    ): Boolean {
        val health = entityHealthService.latest(parent.id)?.status
        if (health == HealthStatus.healthy) {
            logger.debug { "parent ${parent.logText()} of ${entity.logText()} is '$health'" }
            return true
        }

        logger.info { "parent ${parent.logText()} of ${entity.logText()} is not healthy ($health), skipping job" }
        return false
    }

    /**
     * Whether this job has nothing left to do for [entity]. A job that fires when it is done
     * removes itself before it takes a lock; see [execute].
     *
     * A delete request ends every job that keeps an entity as it should be: a diff would find
     * what the destroy removed missing and put it back. So the default is
     * [DeletableEntity.deletionRequested], and [BaseResourceGroupDestroyJob] moves the line to
     * [DeletableEntity.deleted] for the one job that does the removing. An entity that is not
     * deletable ends no job of its own: it goes in one step, and its jobs go with its row (see
     * [execute]).
     */
    open fun isDone(entity: T): Boolean = entity is DeletableEntity && entity.deletionRequested != null

    /**
     * Why this fire is skipped, or null to run it. Unlike [isDone] the job stays scheduled and
     * picks up again on its next tick, so this is for a wait rather than for an end.
     *
     * It is read before the lock is taken, because a job that skips a fire must not compete for
     * one: two jobs that share a lock and repeat on the same interval can fall into step, and the
     * one that fires inside the other's window then never wins it. The reason is logged, so it
     * says what is being waited for. The default skips nothing.
     */
    open fun skipReason(entity: T): String? = null

    /**
     * What this run excludes other runs from. The entity by default; a job that works on a machine
     * names the machine, so everything touching it takes one lock - see
     * [de.solidblocks.cloud.backend.deployment.DeploymentApplyJob].
     */
    open fun lockName(entity: T) = entity.id.toString()

    abstract fun executeForEntity(
        entity: T,
        jobData: JobDataMap,
    ): Boolean

    /** The entity this job's parent gate reads, paired with its status enum; null when there is none. */
    abstract fun parentEntity(entity: T): ParentStatusReference<*>?

    abstract fun entityId(uuid: UUID): ID

    /**
     * Whether the parent's status makes this fire skip, the counterpart of
     * [parentHealthAllowsRun] and named for what it answers: the two gates ask opposite questions,
     * so one name has to say "skip". Records the wait through [onParentNotReady] and logs which of
     * the statuses it found.
     */
    private fun parentStatusSkipsRun(
        status: EntityStatusValue?,
        reference: NamedResourceEntityReference<*, *, *>,
        entity: T,
    ): Boolean {
        when {
            status == null -> {
                logger.info { "parent ${reference.logText()} of ${entity.logText()} has no status, skipping job" }
                onParentNotReady(entity, "waits for ${reference.logText()}, which has no provisioner status yet")
                return true
            }

            status.isError -> {
                logger.error { "parent ${reference.logText()} of ${entity.logText()} has status '$status' skipping job" }
                onParentNotReady(entity, "waits for ${reference.logText()}, whose provisioner status is '$status'")
                return true
            }

            status.isReady -> {
                logger.debug { "parent ${reference.logText()} of ${entity.logText()} has status '$status'" }
            }

            else -> {
                logger.info { "parent ${reference.logText()} of ${entity.logText()} has status '$status' skipping job" }
                onParentNotReady(entity, "waits for ${reference.logText()}, whose provisioner status is '$status'")
                return true
            }
        }
        return false
    }
}
