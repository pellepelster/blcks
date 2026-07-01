package de.solidblocks.cloud.backend.jobs

import de.solidblocks.cloud.api.resources.ResourceGroup
import de.solidblocks.cloud.backend.provisioner.ProvisionerContext
import de.solidblocks.cloud.backend.provisioner.ProvisionerService
import de.solidblocks.cloud.model.Repository
import de.solidblocks.cloud.model.entities.Entity
import de.solidblocks.cloud.model.entities.EntityId
import de.solidblocks.cloud.model.entities.logText
import de.solidblocks.cloud.model.status.EntityStatus
import org.quartz.JobDataMap
import org.springframework.context.ApplicationContext
import kotlin.reflect.KClass

abstract class BaseResourceGroupDiffJob<T : Entity<ID>, ID : EntityId>(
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

        val provisionerService = applicationContext.getBean(ProvisionerService::class.java)

        val resourceGroup = createResourceGroup(entity)
        if (resourceGroup == null) {
            logger.error { "failed to create resource group for ${entity.logText()}" }
            return EntityStatus.error
        }

        /*
        val diff = provisionerService.diff(resourceGroup, ProvisionerContext(entity))

        if (diff == null) {
            logger.error { "failed to create diff for ${entity.logText()}" }
            return EntityStatus.error
        }*/

        // if (diff.any { it.needsApply() }) {
        //  logger.info { "diff for ${entity.logText()} has ${diff.count { it.needsApply() }} changes, scheduling apply" }

        /*
        val activityLogService = applicationContext.getBean(ActivityLogService::class.java)
        val activityLog = activityLogService.start(
            entity,
            ActivityType.ResourceApply,
            "applying resources for ${entity.logText()}"
        )*/

        entityStatusService.latest(entity.id)?.also {
            onDiff(entity, it.status)
        } ?: return EntityStatus.error

//            return EntityStatus.applyPending
        // }

        val currentStatus = entityStatusService.latest(entity)?.status

        // TODO
        if (currentStatus == EntityStatus.unknown) {
            logger.info { "first diff for ${entity.logText()} finished without changes" }
            afterFirstDiff(entity)
            return EntityStatus.ok
        } else {
            logger.info { "diff for ${entity.logText()} finished without changes" }
            return EntityStatus.ok
        }
    }

    abstract fun createResourceGroup(entity: T): ResourceGroup?

    abstract fun onDiff(
        entity: T,
        currentStatus: EntityStatus,
    )

    abstract fun afterFirstDiff(entity: T)
}
