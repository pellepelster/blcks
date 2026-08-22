package de.solidblocks.cloud.controller.jobs

import de.solidblocks.base.entities.EntityId
import de.solidblocks.base.entities.EntityName
import de.solidblocks.base.entities.EntityResourceId
import de.solidblocks.base.entities.NamedResourceEntity
import de.solidblocks.base.entities.logText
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
 * The three statuses are taken as constructor arguments rather than derived from [S]'s tones: a
 * subclass that has not spelled them out is then a compile error instead of a boot-time surprise,
 * and an enum is free to carry more than one entry per tone.
 */
abstract class BaseResourceGroupDiffJob<T, ID, NAME, RESOURCE, S>(
    applicationContext: ApplicationContext,
    repository: Repository<T, ID>,
    loggerName: KClass<*>,
    private val okStatus: S,
    private val pendingStatus: S,
    errorStatus: S,
) : BaseEntityStatusJob<T, ID, S>(applicationContext, repository, loggerName, errorStatus)
    where T : NamedResourceEntity<ID, RESOURCE, NAME>,
          T : HasEntityStatus<S>,
          ID : EntityId,
          NAME : EntityName,
          RESOURCE : EntityResourceId,
          S : Enum<S>,
          S : EntityStatusValue {
    override fun entityStatus(
        entity: T,
        jobData: JobDataMap,
    ): S {
        logger.info { "running diff for ${entity.logText()}" }

        val resourceGroup = createResourceGroup(entity)
        if (resourceGroup == null) {
            logger.error { "failed to create resource group for ${entity.logText()}" }
            return errorStatus
        }

        checkInterrupted("diff")

        val provisionerFactory = applicationContext.getBean(ProvisionerFactory::class.java)

        val diffs =
            provisionerFactory.provisioner(credentials(entity), ansibleTarget(entity)).use { provisioner ->
                when (val result = provisioner.diff(listOf(resourceGroup))) {
                    is Error<Map<ResourceGroup, List<ResourceDiff>>> -> {
                        logger.error { "failed to create diff for ${entity.logText()}: ${result.error}" }
                        return errorStatus
                    }

                    is Success<Map<ResourceGroup, List<ResourceDiff>>> -> result.data
                }
            }

        return if (diffs.entries.flatMap { it.value }.any { it.status != up_to_date }) {
            logger.info { "diff for ${entity.logText()} has changes" }
            // An interrupted diff must not hand work to an apply job the entity no longer owns.
            checkInterrupted("scheduling apply")
            // The status this diff found the entity in, read before the pending status below
            // replaces it - the scheduling itself waits for the lock this run holds.
            val currentStatus = entityStatusService.latest(entity)?.status
            afterUnlock { onDiff(entity, currentStatus) }
            pendingStatus
        } else {
            logger.info { "diff for ${entity.logText()} has no changes" }
            okStatus
        }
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
