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

abstract class BaseResourceGroupDiffJob<T, ID, RESOURCE, S>(
    applicationContext: ApplicationContext,
    repository: Repository<T, ID>,
    loggerName: KClass<*>,
    private val okStatus: S,
    private val pendingStatus: S,
    workingStatus: S,
    errorStatus: S,
    waitingStatus: S? = null,
) : BaseEntityStatusJob<T, ID, S>(
        applicationContext,
        repository,
        loggerName,
        errorStatus,
        runOnStatuses = errorStatus.declaringJavaClass.enumConstants.toSet() - workingStatus,
        waitingStatus = waitingStatus,
    )
    where T : ResourceEntity<ID, RESOURCE>,
          T : HasEntityStatus<S>,
          ID : EntityId,
          RESOURCE : EntityResourceId,
          S : Enum<S>,
          S : EntityStatusValue {
    private val activityLogService = applicationContext.getBean(ActivityLogService::class.java)

    init {
        require(workingStatus !in setOf(okStatus, pendingStatus, errorStatus)) {
            "'workingStatus' $workingStatus is also a status this diff reports, which it would then never run on again"
        }
    }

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
            checkInterrupted("scheduling apply")
            recordDiff(entity, currentStatus, diffs.values.flatten())
            afterUnlock { onDiff(entity, currentStatus) }
            pendingStatus
        } else {
            logger.info { "diff for ${entity.logText()} has no changes" }
            okStatus
        }
    }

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

    open fun credentials(entity: T): List<ProviderCredentials> = emptyList()

    open fun ansibleTarget(entity: T): AnsibleTarget? = null

    abstract fun createResourceGroup(entity: T): ResourceGroup?

    abstract fun onDiff(
        entity: T,
        currentStatus: S?,
    )
}
