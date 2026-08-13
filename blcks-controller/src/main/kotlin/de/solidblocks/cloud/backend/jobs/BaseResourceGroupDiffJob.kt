package de.solidblocks.cloud.backend.jobs

import de.solidblocks.cloud.api.Error
import de.solidblocks.cloud.api.Success
import de.solidblocks.cloud.api.diff.ResourceDiff
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.up_to_date
import de.solidblocks.cloud.api.resources.ResourceGroup
import de.solidblocks.cloud.backend.provisioner.Provisioner
import de.solidblocks.cloud.model.Repository
import de.solidblocks.cloud.model.entities.EntityId
import de.solidblocks.cloud.model.entities.EntityName
import de.solidblocks.cloud.model.entities.EntityResourceId
import de.solidblocks.cloud.model.entities.NamedResourceEntity
import de.solidblocks.cloud.model.entities.logText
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

        val provisioner = applicationContext.getBean(Provisioner::class.java)

        val resourceGroup = createResourceGroup(entity)
        if (resourceGroup == null) {
            logger.error { "failed to create resource group for ${entity.logText()}" }
            return errorStatus
        }

        val diffs =
            when (val result = provisioner.diff(listOf(resourceGroup))) {
                is Error<Map<ResourceGroup, List<ResourceDiff>>> -> {
                    logger.error { "failed to create diff for ${entity.logText()}: ${result.error}" }
                    return errorStatus
                }

                is Success<Map<ResourceGroup, List<ResourceDiff>>> -> result.data
            }

        return if (diffs.entries.flatMap { it.value }.any { it.status != up_to_date }) {
            logger.info { "diff for ${entity.logText()} has changes" }
            onDiff(entity, entityStatusService.latest(entity)?.status)
            pendingStatus
        } else {
            logger.info { "diff for ${entity.logText()} has no changes" }
            okStatus
        }
    }

    abstract fun createResourceGroup(entity: T): ResourceGroup?

    /** [currentStatus] is null when the entity had no status row yet. */
    abstract fun onDiff(
        entity: T,
        currentStatus: S?,
    )

    abstract fun afterFirstDiff(entity: T)
}
