package de.solidblocks.cloud.controller.jobs

import de.solidblocks.base.entities.EntityId
import de.solidblocks.base.entities.EntityResourceId
import de.solidblocks.base.entities.ResourceEntity
import de.solidblocks.cloud.api.Error
import de.solidblocks.cloud.api.Success
import de.solidblocks.cloud.api.diff.ResourceDiff
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.up_to_date
import de.solidblocks.cloud.api.diff.activityLogEntries
import de.solidblocks.cloud.api.resources.ResourceGroup
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.controller.provisioner.AnsibleTarget
import de.solidblocks.cloud.controller.provisioner.ProviderCredentials
import de.solidblocks.cloud.controller.provisioner.ProvisionerFactory
import de.solidblocks.cloud.model.Repository
import de.solidblocks.cloud.model.log.ActivityLogSeverity
import de.solidblocks.cloud.model.status.EntityStatusValue
import de.solidblocks.cloud.model.status.HasEntityStatus
import org.quartz.JobDataMap
import org.springframework.context.ApplicationContext
import kotlin.reflect.KClass

/**
 * The four statuses are taken as constructor arguments rather than derived from [S]'s tones: a
 * subclass that has not spelled them out is then a compile error instead of a boot-time surprise,
 * and an enum is free to carry more than one entry per tone.
 *
 * [workingStatus] is not diffed, only excluded: it is what the apply job of the same entity records
 * while it runs, and a diff of a half-applied entity reports drift the apply is in the middle of
 * removing. It would record that drift in the activity log and overwrite `working` with
 * [pendingStatus], so the apply's own finish would then read as a change from pending that never
 * happened. Both jobs of a server take one lock and could never overlap; a deployment's apply locks
 * on the machine it provisions onto (see
 * [de.solidblocks.cloud.backend.deployment.DeploymentApplyJob.lockName]) and its diff on the
 * deployment, so for deployments this gate is what keeps the two apart.
 */
abstract class BaseResourceGroupDiffJob<T, ID, RESOURCE, S>(
    applicationContext: ApplicationContext,
    repository: Repository<T, ID>,
    loggerName: KClass<*>,
    private val okStatus: S,
    private val pendingStatus: S,
    workingStatus: S,
    errorStatus: S,
) : BaseEntityStatusJob<T, ID, S>(
        applicationContext,
        repository,
        loggerName,
        errorStatus,
        runOnStatuses = errorStatus.declaringJavaClass.enumConstants.toSet() - workingStatus,
    )
    where T : ResourceEntity<ID, RESOURCE>,
          T : HasEntityStatus<S>,
          ID : EntityId,
          RESOURCE : EntityResourceId,
          S : Enum<S>,
          S : EntityStatusValue {
    private val activityLogService = applicationContext.getBean(ActivityLogService::class.java)

    // Fails the Spring context rather than the first fire, as [BaseEntityStatusJob] does. A working
    // status that is also one of the three this job reports would gate the job out of a status it
    // is the only one to leave again.
    init {
        require(workingStatus !in setOf(okStatus, pendingStatus, errorStatus)) {
            "'workingStatus' $workingStatus is also a status this diff reports, which it would then never run on again"
        }
    }

    // The status this diff found the entity in - handed down by the base class rather than read
    // again, so it stays the status from before this run whatever the run records. Both what is
    // recorded and whether an apply is scheduled hang off it.
    override fun entityStatus(
        entity: T,
        currentStatus: S?,
        jobData: JobDataMap,
    ): S {
        logger.info { "running diff for ${entity.logText()}" }

        val resourceGroup = createResourceGroup(entity)
        if (resourceGroup == null) {
            logger.error { "failed to create resource group for ${entity.logText()}" }
            recordFailure(entity, currentStatus, "could not determine what ${entity.logText()} is made of")
            return errorStatus
        }

        checkInterrupted("diff")

        val provisionerFactory = applicationContext.getBean(ProvisionerFactory::class.java)

        val diffs =
            provisionerFactory.provisioner(credentials(entity), ansibleTarget(entity)).use { provisioner ->
                when (val result = provisioner.diff(listOf(resourceGroup))) {
                    is Error<Map<ResourceGroup, List<ResourceDiff>>> -> {
                        logger.error { "failed to create diff for ${entity.logText()}: ${result.error}" }
                        recordFailure(entity, currentStatus, "diff for ${entity.logText()} failed: ${result.error}")
                        return errorStatus
                    }

                    is Success<Map<ResourceGroup, List<ResourceDiff>>> -> result.data
                }
            }

        return if (diffs.entries.flatMap { it.value }.any { it.status != up_to_date }) {
            logger.info { "diff for ${entity.logText()} has changes" }
            // An interrupted diff must not hand work to an apply job the entity no longer owns.
            checkInterrupted("scheduling apply")
            recordDiff(entity, currentStatus, diffs.values.flatten())
            afterUnlock { onDiff(entity, currentStatus) }
            pendingStatus
        } else {
            logger.info { "diff for ${entity.logText()} has no changes" }
            okStatus
        }
    }

    /**
     * Records what the diff found in [entity]'s activity log: one entry per resource with
     * something to do about it, its changes hanging under it.
     *
     * Only when this run is what moves the entity into [pendingStatus]. A diff runs every few
     * seconds, so an entity carrying drift nothing applies - a server that is `ok`, whose
     * `onDiff` declines to apply it - would otherwise repeat the same entries for as long as it
     * stays that way. The cost is that a change set that shifts while the entity is already
     * pending is not recorded again.
     */
    private fun recordDiff(
        entity: T,
        currentStatus: S?,
        diffs: List<ResourceDiff>,
    ) {
        if (currentStatus == pendingStatus) {
            return
        }

        diffs.activityLogEntries().forEach { entry ->
            val severity = if (entry.warning) ActivityLogSeverity.warning else ActivityLogSeverity.info
            val parent = activityLogService.log(entity, severity, entry.line)
            entry.changes.forEach { activityLogService.log(entity, ActivityLogSeverity.info, it, parent) }
        }
    }

    /**
     * Records a diff that could not run at all, gated like [recordDiff] so a run that keeps
     * failing says so once rather than every few seconds.
     */
    private fun recordFailure(
        entity: T,
        currentStatus: S?,
        message: String,
    ) {
        if (currentStatus == errorStatus) {
            return
        }

        activityLogService.log(entity, ActivityLogSeverity.error, message)
    }

    /**
     * The credentials the providers of this entity's resources need; resolved here rather than
     * injected because which provider is involved is a property of the entity, not of the job.
     */
    open fun credentials(entity: T): List<ProviderCredentials> = emptyList()

    /**
     * Where an ansible run of this entity reports its events, and whose deployment they belong to.
     * Null when the entity provisions nothing ansible touches; the run's own id is minted by the
     * factory, so two runs of the same entity are still told apart.
     */
    open fun ansibleTarget(entity: T): AnsibleTarget? = null

    abstract fun createResourceGroup(entity: T): ResourceGroup?

    /** [currentStatus] is null when the entity had no status row yet. */
    abstract fun onDiff(
        entity: T,
        currentStatus: S?,
    )
}
