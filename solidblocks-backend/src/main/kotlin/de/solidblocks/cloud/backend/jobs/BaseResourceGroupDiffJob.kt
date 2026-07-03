package de.solidblocks.cloud.backend.jobs

import de.solidblocks.cloud.api.Error
import de.solidblocks.cloud.api.Success
import de.solidblocks.cloud.api.diff.ResourceDiff
import de.solidblocks.cloud.api.diff.ResourceDiffStatus.up_to_date
import de.solidblocks.cloud.api.resources.ResourceGroup
import de.solidblocks.cloud.backend.log.ActivityLogService
import de.solidblocks.cloud.backend.provisioner.Provisioner
import de.solidblocks.cloud.model.Repository
import de.solidblocks.cloud.model.entities.Entity
import de.solidblocks.cloud.model.entities.EntityId
import de.solidblocks.cloud.model.entities.EntityName
import de.solidblocks.cloud.model.entities.EntityResourceId
import de.solidblocks.cloud.model.entities.NamedEntity
import de.solidblocks.cloud.model.entities.NamedResourceEntity
import de.solidblocks.cloud.model.entities.logText
import de.solidblocks.cloud.model.status.EntityStatus
import org.quartz.JobDataMap
import org.springframework.context.ApplicationContext
import kotlin.apply
import kotlin.reflect.KClass

abstract class BaseResourceGroupDiffJob<T : NamedResourceEntity<ID, RESOURCE, NAME>, ID : EntityId, NAME : EntityName, RESOURCE : EntityResourceId>(
    applicationContext: ApplicationContext,
    repository: Repository<T, ID>,
    loggerName: KClass<*>,
) : BaseEntityStatusJob<T, ID>(
    applicationContext,
    repository,
    loggerName,
    EntityStatus.entries.toSet(),
) {
    override fun entityStatus(
        entity: T,
        jobData: JobDataMap,
    ): EntityStatus {
        logger.info { "running diff for ${entity.logText()}" }

        val provisioner = applicationContext.getBean(Provisioner::class.java)

        val resourceGroup = createResourceGroup(entity)
        if (resourceGroup == null) {
            logger.error { "failed to create resource group for ${entity.logText()}" }
            return EntityStatus.error
        }

        val diffs = when (val result = provisioner.diff(listOf(resourceGroup))) {
            is Error<Map<ResourceGroup, List<ResourceDiff>>> -> {
                logger.error { "failed to create diff for ${entity.logText()}: ${result.error}" }
                return EntityStatus.error
            }

            is Success<Map<ResourceGroup, List<ResourceDiff>>> -> result.data
        }


        logger.info { "running diff for ${entity.logText()}" }
        return if (diffs.entries.flatMap { it.value }.any { it.status != up_to_date }) {
            logger.info { "diff for ${entity.logText()} has changes" }
            EntityStatus.applyPending
        } else {
            logger.info { "diff for ${entity.logText()} has no changes" }
            EntityStatus.ok
        }

        /*
        val currentStatus = entityStatusService.latest(entity)?.status

        // TODO
        if (currentStatus == EntityStatus.unknown) {
            logger.info { "first diff for ${entity.logText()} finished without changes" }
            afterFirstDiff(entity)
            return EntityStatus.ok
        } else {
            logger.info { "diff for ${entity.logText()} finished without changes" }
            return EntityStatus.ok
        }*/
    }

    abstract fun createResourceGroup(entity: T): ResourceGroup?

    abstract fun onDiff(
        entity: T,
        currentStatus: EntityStatus,
    )

    abstract fun afterFirstDiff(entity: T)
}
