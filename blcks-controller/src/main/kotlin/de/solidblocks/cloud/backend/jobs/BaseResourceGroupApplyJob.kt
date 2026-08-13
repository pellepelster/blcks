package de.solidblocks.cloud.backend.jobs

import de.solidblocks.cloud.api.Error
import de.solidblocks.cloud.api.Success
import de.solidblocks.cloud.api.diff.ResourceDiff
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.up_to_date
import de.solidblocks.cloud.api.resources.ResourceGroup
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.backend.provisioner.Provisioner
import de.solidblocks.cloud.model.Repository
import de.solidblocks.cloud.model.entities.EntityId
import de.solidblocks.cloud.model.entities.EntityName
import de.solidblocks.cloud.model.entities.EntityResourceId
import de.solidblocks.cloud.model.entities.NamedResourceEntity
import de.solidblocks.cloud.model.entities.logText
import de.solidblocks.cloud.model.status.EntityStatusValue
import de.solidblocks.cloud.model.status.HasEntityStatus
import kotlinx.coroutines.runBlocking
import org.quartz.JobDataMap
import org.springframework.context.ApplicationContext
import kotlin.reflect.KClass

abstract class BaseResourceGroupApplyJob<T, ID, NAME, RESOURCE, S>(
    applicationContext: ApplicationContext,
    repository: Repository<T, ID>,
    loggerName: KClass<*>,
    private val okStatus: S,
    errorStatus: S,
) : BaseEntityStatusJob<T, ID, S>(applicationContext, repository, loggerName, errorStatus)
    where T : NamedResourceEntity<ID, RESOURCE, NAME>,
          T : HasEntityStatus<S>,
          ID : EntityId,
          NAME : EntityName,
          RESOURCE : EntityResourceId,
          S : Enum<S>,
          S : EntityStatusValue {
    private val provisioner = applicationContext.getBean(Provisioner::class.java)

    override fun entityStatus(
        entity: T,
        jobData: JobDataMap,
    ): S {
        logger.info { "running apply for ${entity.logText()}" }

        val activityLog = applicationContext.getBean(ActivityLogService::class.java)

        val resourceGroup = createResourceGroup(entity)
        if (resourceGroup == null) {
            logger.error { "failed to create resource group for ${entity.logText()}" }
            return errorStatus
        }

        val resourceGroupDiffs =
            when (val result = provisioner.diff(listOf(resourceGroup))) {
                is Error<Map<ResourceGroup, List<ResourceDiff>>> -> {
                    logger.error { "failed to create diff for ${entity.logText()}: ${result.error}" }
                    return errorStatus
                }

                is Success<Map<ResourceGroup, List<ResourceDiff>>> -> result.data
            }

        for (resourceGroupDiff in resourceGroupDiffs) {
            if (resourceGroupDiff.value.any { it.status != up_to_date }) {
                val result =
                    runBlocking {
                        provisioner.apply(resourceGroupDiff.value.map { it.resource })
                    }
                when (result) {
                    is Error<Unit> -> {
                        logger.error { "apply failed for ${entity.logText()}" }
                        return errorStatus
                    }

                    is Success<Unit> -> {
                        logger.info { "apply finished for ${entity.logText()}" }
                    }
                }
            }
        }

        return okStatus
    }

    abstract fun createResourceGroup(entity: T): ResourceGroup?
}
