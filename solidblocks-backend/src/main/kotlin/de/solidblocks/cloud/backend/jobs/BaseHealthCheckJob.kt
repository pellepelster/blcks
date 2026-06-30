package de.solidblocks.cloud.backend.jobs

import de.solidblocks.cloud.backend.health.EntityHealthService
import de.solidblocks.cloud.model.Repository
import de.solidblocks.cloud.model.entities.Entity
import de.solidblocks.cloud.model.entities.EntityId
import de.solidblocks.cloud.model.entities.logText
import de.solidblocks.cloud.model.status.EntityHealthStatus
import org.quartz.JobDataMap
import org.springframework.context.ApplicationContext
import kotlin.reflect.KClass

abstract class BaseHealthCheckJob<T : Entity<ID>, ID : EntityId>(
    applicationContext: ApplicationContext,
    repository: Repository<T, ID>,
    loggerName: KClass<*>,
) : BaseEntityJob<T, ID>(applicationContext, repository, loggerName) {
    private val entityHealthService = applicationContext.getBean(EntityHealthService::class.java)

    override fun executeForEntity(
        entity: T,
        jobData: JobDataMap,
    ): Boolean {
        logger.info { "running health check for ${entity.logText()}" }

        val currentStatus = entityHealthService.latest(entity)
        val health = healthCheck(entity, jobData)

        if (health == EntityHealthStatus.healthy && currentStatus.status != health) {
            onHealthy(entity)
        }

        entityHealthService.updateStatus(entity.id, health)
        return true
    }

    abstract fun healthCheck(
        entity: T,
        jobData: JobDataMap,
    ): EntityHealthStatus

    abstract fun onHealthy(entity: T)
}
