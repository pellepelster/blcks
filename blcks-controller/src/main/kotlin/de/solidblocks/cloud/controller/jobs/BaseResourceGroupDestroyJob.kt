package de.solidblocks.cloud.controller.jobs

import de.solidblocks.base.entities.DeletableEntity
import de.solidblocks.base.entities.EntityId
import de.solidblocks.base.entities.EntityResourceId
import de.solidblocks.base.entities.ResourceEntity
import de.solidblocks.cloud.api.Error
import de.solidblocks.cloud.api.RunCancellation
import de.solidblocks.cloud.api.Success
import de.solidblocks.cloud.api.resources.BaseInfrastructureResource
import de.solidblocks.cloud.api.resources.ResourceGroup
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.controller.provisioner.ActivityLogContext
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

abstract class BaseResourceGroupDestroyJob<T, ID, RESOURCE, S>(
    applicationContext: ApplicationContext,
    repository: Repository<T, ID>,
    loggerName: KClass<*>,
    private val okStatus: S,
    workingStatus: S,
    errorStatus: S,
) : BaseEntityStatusJob<T, ID, S>(
        applicationContext,
        repository,
        loggerName,
        errorStatus,
        runningStatus = workingStatus,
    )
    where T : ResourceEntity<ID, RESOURCE>,
          T : HasEntityStatus<S>,
          ID : EntityId,
          RESOURCE : EntityResourceId,
          S : Enum<S>,
          S : EntityStatusValue {
    private val provisionerFactory = applicationContext.getBean(ProvisionerFactory::class.java)

    private val activityLogService = applicationContext.getBean(ActivityLogService::class.java)

    override fun isDone(entity: T) = entity is DeletableEntity && entity.deleted != null

    open fun holdAfterDestroy(entity: T): DeletionDecision = DeletionDecision.Proceed

    open fun afterDestroy(
        entity: T,
        skipped: List<BaseInfrastructureResource<*>>,
    ) {
    }

    open fun credentials(entity: T): List<ProviderCredentials> = emptyList()

    open fun ansibleTarget(entity: T): AnsibleTarget? = null

    override fun entityStatus(
        entity: T,
        currentStatus: S?,
        jobData: JobDataMap,
    ): S {
        logger.info { "running destroy for ${entity.logText()}" }

        val resourceGroup = createResourceGroup(entity)
        if (resourceGroup == null) {
            logger.error { "failed to create resource group for ${entity.logText()}" }
            return errorStatus
        }

        checkInterrupted("destroy")

        val log = ActivityLogContext(activityLogService, entity)
        val skipped = mutableListOf<BaseInfrastructureResource<*>>()

        provisionerFactory
            .provisioner(credentials(entity), ansibleTarget(entity), listOf(RunCancellation { isInterrupted }))
            .use { provisioner ->
                when (val result = provisioner.destroy(listOf(resourceGroup), log, skipped)) {
                    is Error<Unit> -> {
                        checkInterrupted("destroy")
                        logger.error { "destroy failed for ${entity.logText()}: ${result.error}" }
                        return errorStatus
                    }

                    is Success<Unit> -> {
                        logger.info { "destroy finished for ${entity.logText()}" }
                    }
                }
            }

        checkInterrupted("holdAfterDestroy")
        when (val decision = holdAfterDestroy(entity)) {
            is DeletionDecision.Hold -> {
                logger.warn { "${entity.logText()} is not recorded as removed: ${decision.reason}" }
                activityLogService.log(entity, ActivityLogSeverity.warning, "not recorded as removed: ${decision.reason}")
                return errorStatus
            }

            DeletionDecision.Proceed -> Unit
        }

        checkInterrupted("afterDestroy")
        afterDestroy(entity, skipped)

        return okStatus
    }

    abstract fun createResourceGroup(entity: T): ResourceGroup?
}
