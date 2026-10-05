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

    open fun credentials(entity: T): List<ProviderCredentials> = emptyList()

    open fun ansibleTarget(entity: T): AnsibleTarget? = null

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

        provisionerFactory
            .provisioner(
                credentials(entity),
                ansibleTarget(entity),
                runAttributes(entity) + RunCancellation { isInterrupted },
            ).use { provisioner ->
                val resourceGroupDiffs =
                    when (val result = provisioner.diff(listOf(resourceGroup))) {
                        is Error<Map<ResourceGroup, List<ResourceDiff>>> -> {
                            checkInterrupted("diff")
                            logger.error { "failed to create diff for ${entity.logText()}: ${result.error}" }
                            return errorStatus
                        }

                        is Success<Map<ResourceGroup, List<ResourceDiff>>> -> result.data
                    }

                for (resourceGroupDiff in resourceGroupDiffs) {
                    checkInterrupted("apply")

                    if (resourceGroupDiff.value.any { it.status != up_to_date }) {
                        val result = provisioner.apply(mapOf(resourceGroupDiff.key to resourceGroupDiff.value))
                        when (result) {
                            is Error<Unit> -> {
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
