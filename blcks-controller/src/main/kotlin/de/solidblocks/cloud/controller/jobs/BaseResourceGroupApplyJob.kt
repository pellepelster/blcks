package de.solidblocks.cloud.controller.jobs

import de.solidblocks.base.entities.EntityId
import de.solidblocks.base.entities.EntityResourceId
import de.solidblocks.base.entities.ResourceEntity
import de.solidblocks.cloud.api.Error
import de.solidblocks.cloud.api.RunCancellation
import de.solidblocks.cloud.api.Success
import de.solidblocks.cloud.api.diff.ResourceDiff
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.up_to_date
import de.solidblocks.cloud.api.resources.ResourceGroup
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
 * [workingStatus] is required rather than defaulted, like the diff job's three: an apply takes as
 * long as the provisioner does, so a subclass that has not said what the entity reads meanwhile is
 * a compile error rather than an entity stuck at its old status.
 */
abstract class BaseResourceGroupApplyJob<T, ID, RESOURCE, S>(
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

    open fun afterApply(entity: T) {
    }

    /**
     * The credentials the providers of this entity's resources need; resolved here rather than
     * injected because which provider is involved is a property of the entity, not of the job.
     */
    open fun credentials(entity: T): List<ProviderCredentials> = emptyList()

    /**
     * Where an ansible run of this entity reports its events, and whose deployment they belong to.
     * Null when the entity provisions nothing ansible touches. The factory mints the run id, so two
     * runs of one entity are still told apart.
     */
    open fun ansibleTarget(entity: T): AnsibleTarget? = null

    /**
     * Per-run data the provisioners of this entity are handed, keyed by type, such as where an
     * access key created during the run goes. Resolved per entity, because only the job knows which
     * entity is being applied.
     */
    open fun runAttributes(entity: T): List<Any> = emptyList()

    override fun entityStatus(
        entity: T,
        currentStatus: S?,
        jobData: JobDataMap,
    ): S {
        logger.info { "running apply for ${entity.logText()}" }

        val resourceGroup = createResourceGroup(entity)
        if (resourceGroup == null) {
            logger.error { "failed to create resource group for ${entity.logText()}" }
            return errorStatus
        }

        checkInterrupted("diff")

        // The run is handed this job's interrupt, so a provisioner that would otherwise wait
        // minutes - an ansible playbook, a machine that never answers - gives up when the job is
        // asked to stop. Between groups is too coarse for that; see [checkInterrupted] below.
        provisionerFactory
            .provisioner(
                credentials(entity),
                ansibleTarget(entity),
                runAttributes(entity) + RunCancellation { isInterrupted },
            ).use { provisioner ->
                val resourceGroupDiffs =
                    when (val result = provisioner.diff(listOf(resourceGroup))) {
                        is Error<Map<ResourceGroup, List<ResourceDiff>>> -> {
                            // A run this job called off failed because it was called off, so it is
                            // reported as interrupted rather than written up as an error.
                            checkInterrupted("diff")
                            logger.error { "failed to create diff for ${entity.logText()}: ${result.error}" }
                            return errorStatus
                        }

                        is Success<Map<ResourceGroup, List<ResourceDiff>>> -> result.data
                    }

                for (resourceGroupDiff in resourceGroupDiffs) {
                    // Between groups, never inside one: a half-applied group is what the next run
                    // reconciles, an interrupted single resource is not.
                    checkInterrupted("apply")

                    if (resourceGroupDiff.value.any { it.status != up_to_date }) {
                        // The diff-driven overload, not the bare resource list: it destroys a resource
                        // whose change needs a re-create, refuses a group holding a duplicate, and
                        // skips what is up to date. The bare list would re-apply everything.
                        val result = provisioner.apply(mapOf(resourceGroupDiff.key to resourceGroupDiff.value))
                        when (result) {
                            is Error<Unit> -> {
                                // See the diff above: an apply that was called off is not a failure.
                                checkInterrupted("apply")
                                logger.error { "apply failed for ${entity.logText()}: ${result.error}" }
                                return errorStatus
                            }

                            is Success<Unit> -> {
                                logger.info { "apply finished for ${entity.logText()}" }
                            }
                        }
                    }
                }
            }

        checkInterrupted("afterApply")
        afterApply(entity)

        return okStatus
    }

    abstract fun createResourceGroup(entity: T): ResourceGroup?
}
