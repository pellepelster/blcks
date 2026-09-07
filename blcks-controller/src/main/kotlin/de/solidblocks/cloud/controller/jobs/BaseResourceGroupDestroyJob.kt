package de.solidblocks.cloud.controller.jobs

import de.solidblocks.base.entities.EntityId
import de.solidblocks.base.entities.EntityResourceId
import de.solidblocks.base.entities.ResourceEntity
import de.solidblocks.cloud.api.Error
import de.solidblocks.cloud.api.Success
import de.solidblocks.cloud.api.resources.BaseInfrastructureResource
import de.solidblocks.cloud.api.resources.ResourceGroup
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.controller.provisioner.ActivityLogContext
import de.solidblocks.cloud.controller.provisioner.AnsibleTarget
import de.solidblocks.cloud.controller.provisioner.ProviderCredentials
import de.solidblocks.cloud.controller.provisioner.ProvisionerFactory
import de.solidblocks.cloud.model.Repository
import de.solidblocks.cloud.model.status.EntityStatusValue
import de.solidblocks.cloud.model.status.HasEntityStatus
import org.quartz.JobDataMap
import org.springframework.context.ApplicationContext
import kotlin.reflect.KClass

/**
 * The counterpart of [BaseResourceGroupApplyJob]: takes down what [createResourceGroup] says the
 * entity is made of, and hands the entity to [afterDestroy] once nothing that could be removed is
 * left. The three statuses are spelled out for the same reason the apply job spells its out.
 *
 * Meant to recur until it went through: a removal at a provider fails as readily as a creation,
 * and a run that stopped at the first failure leaves the rest for the next one - what is already
 * gone is skipped, so a repeat costs nothing. It is the subclass that retires the job once
 * [afterDestroy] recorded the removal (see [BaseEntityJob.isRetired]); the base class does not
 * know what "recorded" is for its entity.
 *
 * A resource nobody can destroy is not a failure: the run says so in the activity log and goes on,
 * because no retry would close that gap. What stays behind is then a known one, named in the log.
 *
 * Every line goes to the entity's activity log, unbuffered: a destroy runs once per request, and
 * what it removed should show while it happens.
 */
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

    /**
     * Called once every resource that could be destroyed is gone; [skipped] names the ones that
     * could not be, so a subclass can record what stays behind. Not called for a run that failed.
     */
    open fun afterDestroy(
        entity: T,
        skipped: List<BaseInfrastructureResource<*>>,
    ) {
    }

    /**
     * The credentials the providers of this entity's resources need; resolved here rather than
     * injected because which provider is involved is a property of the entity, not of the job.
     */
    open fun credentials(entity: T): List<ProviderCredentials> = emptyList()

    /**
     * Where an ansible run of this entity reports its events, and whose deployment they belong to.
     * Null when the entity provisions nothing ansible touches.
     */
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

        provisionerFactory.provisioner(credentials(entity), ansibleTarget(entity)).use { provisioner ->
            when (val result = provisioner.destroy(listOf(resourceGroup), log, skipped)) {
                is Error<Unit> -> {
                    logger.error { "destroy failed for ${entity.logText()}: ${result.error}" }
                    return errorStatus
                }

                is Success<Unit> -> {
                    logger.info { "destroy finished for ${entity.logText()}" }
                }
            }
        }

        checkInterrupted("afterDestroy")
        afterDestroy(entity, skipped)

        return okStatus
    }

    abstract fun createResourceGroup(entity: T): ResourceGroup?
}
