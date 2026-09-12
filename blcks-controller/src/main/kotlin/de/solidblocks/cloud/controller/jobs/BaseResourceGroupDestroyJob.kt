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

/**
 * The counterpart of [BaseResourceGroupApplyJob]: takes down what [createResourceGroup] says the
 * entity is made of, and hands the entity to [afterDestroy] once nothing removable is left. The
 * three statuses are spelled out, like the apply job's.
 *
 * Meant to recur until it goes through: a removal fails as readily as a creation, and a run that
 * stopped at the first failure leaves the rest for the next. What is gone is skipped, so a repeat
 * costs nothing. The job removes itself once [afterDestroy] recorded the removal (see [isDone]).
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
     * The destroy is the one job a delete request does not end; it is what the request starts.
     * It ends at [DeletableEntity.deleted] instead: once the row says the delete is complete, a
     * run that fires after that has nothing left to do.
     */
    override fun isDone(entity: T) = entity is DeletableEntity && entity.deleted != null

    /**
     * Whether the entity may be recorded as removed once every resource that could be destroyed
     * is gone; see [DeletionDecision]. Asked after a removal that went through and
     * before [afterDestroy], so a subclass can confirm from a source of its own that the removal
     * did what it had to, a final backup say, before the record that starts the next destroy is
     * written. A hold fails the run, is written to the activity log, and is asked again on the
     * next run. [DeletionDecision.Proceed] by default.
     */
    open fun holdAfterDestroy(entity: T): DeletionDecision = DeletionDecision.Proceed

    /**
     * Called once every resource that could be destroyed is gone and [holdAfterDestroy] says
     * proceed; [skipped] names the ones that could not be, so a subclass can record what
     * stays behind. Not called for a run that failed.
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

        // See [BaseResourceGroupApplyJob]: the run gives up when this job is asked to stop.
        provisionerFactory
            .provisioner(credentials(entity), ansibleTarget(entity), listOf(RunCancellation { isInterrupted }))
            .use { provisioner ->
                when (val result = provisioner.destroy(listOf(resourceGroup), log, skipped)) {
                    is Error<Unit> -> {
                        // A run this job called off failed because it was called off, so it is
                        // reported as interrupted rather than written up as an error.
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
