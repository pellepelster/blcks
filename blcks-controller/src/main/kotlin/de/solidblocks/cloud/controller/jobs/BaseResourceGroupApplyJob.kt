package de.solidblocks.cloud.controller.jobs

import de.solidblocks.base.entities.EntityId
import de.solidblocks.base.entities.EntityResourceId
import de.solidblocks.base.entities.ResourceEntity
import de.solidblocks.cloud.api.Error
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
 * [workingStatus] is required rather than defaulted for the same reason the diff job spells its
 * three out: an apply takes as long as the provisioner does, so a subclass that has not said what
 * the entity reads meanwhile is a compile error instead of an entity stuck at its old status.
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
     * Null when the entity provisions nothing ansible touches; the run's own id is minted by the
     * factory, so two runs of the same entity are still told apart.
     */
    open fun ansibleTarget(entity: T): AnsibleTarget? = null

    /**
     * Per-run data the provisioners of this entity are handed, keyed by type - where an access
     * key created during the run is put, for example. Resolved per entity because what the data
     * is bound to is a property of the entity, and only the job knows which one is being applied.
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

        provisionerFactory.provisioner(credentials(entity), ansibleTarget(entity), runAttributes(entity)).use { provisioner ->
            val resourceGroupDiffs =
                when (val result = provisioner.diff(listOf(resourceGroup))) {
                    is Error<Map<ResourceGroup, List<ResourceDiff>>> -> {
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
                    // The diff-driven overload, not the bare resource list: it is what destroys a
                    // resource whose change needs a re-create before applying it again, refuses to
                    // touch a group holding a duplicate, and skips what is already up to date -
                    // the bare list would re-apply everything and leave re-creates undone while
                    // still reporting ok.
                    val result = provisioner.apply(mapOf(resourceGroupDiff.key to resourceGroupDiff.value))
                    when (result) {
                        is Error<Unit> -> {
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
