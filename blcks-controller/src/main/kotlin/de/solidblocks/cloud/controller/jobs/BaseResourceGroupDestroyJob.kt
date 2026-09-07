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
 * entity is made of, and hands the entity to [afterDestroy] once nothing removable is left. The
 * three statuses are spelled out, like the apply job's.
 *
 * Meant to recur until it goes through: a removal fails as readily as a creation, and a run that
 * stopped at the first failure leaves the rest for the next. What is gone is skipped, so a repeat
 * costs nothing. The subclass retires the job once [afterDestroy] recorded the removal (see
 * [BaseEntityJob.isRetired]).
 *
 * A resource nobody can destroy is not a failure: no retry would close that gap, so the run says so
 * in the activity log and goes on.
 *
 * Every line goes to the entity's activity log, unbuffered, because a destroy runs once per request.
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
     * Whether the destroy may take the entity apart now. False leaves it as it is: nothing is
     * removed, [afterDestroy] is not called, the status it had is written back unchanged - an
     * entity with none reads as ok, having had nothing done to it - and the job stays scheduled to
     * ask again on its next run. So a subclass answers false for a condition that clears on its
     * own, never for one that needs a hand.
     *
     * A subclass says why in its own log and not in the activity log: this is asked every interval,
     * and one entry per ask would bury what the entity actually did.
     */
    open fun destroyAllowed(entity: T): Boolean = true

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

        // Before the resource group is built, so a run that may not destroy costs no provider call.
        if (!destroyAllowed(entity)) {
            return currentStatus ?: okStatus
        }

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
