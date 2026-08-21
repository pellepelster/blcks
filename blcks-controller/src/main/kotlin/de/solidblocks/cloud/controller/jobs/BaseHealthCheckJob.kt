package de.solidblocks.cloud.controller.jobs

import de.solidblocks.base.SolidblocksBaseConfiguration
import de.solidblocks.base.entities.Entity
import de.solidblocks.base.entities.EntityId
import de.solidblocks.base.entities.logText
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.backend.health.EntityHealthService
import de.solidblocks.cloud.model.Repository
import org.quartz.JobDataMap
import org.springframework.context.ApplicationContext
import kotlin.reflect.KClass

abstract class BaseHealthCheckJob<T : Entity<ID>, ID : EntityId>(
    applicationContext: ApplicationContext,
    repository: Repository<T, ID>,
    loggerName: KClass<*>,
) : BaseEntityJob<T, ID>(applicationContext, repository, loggerName) {
    private val entityHealthService = applicationContext.getBean(EntityHealthService::class.java)

    private val baseConfiguration = applicationContext.getBean(SolidblocksBaseConfiguration::class.java)

    // Health checks only observe the entity; sharing the entity lock with the
    // diff/apply jobs starves them when the triggers fire on the same tick.
    override fun lockName(entity: T) = "healthcheck-${entity.id}"

    override fun executeForEntity(
        entity: T,
        jobData: JobDataMap,
    ): Boolean {
        logger.info { "running health check for ${entity.logText()}" }

        val latestHealth = entityHealthService.latest(entity)

        checkInterrupted("health check")
        val health = healthCheck(entity, jobData)

        if (health == HealthStatus.healthy && latestHealth?.status != health) {
            logger.info { "${entity.logText()} changed to healthy" }
        }

        entityHealthService.updateStatus(entity, health)

        // Not healthy (including unknown) checks run at the faster failed cadence so
        // recovery is detected quickly; healthy entities back off to the normal one.
        val interval =
            if (health == HealthStatus.healthy) {
                baseConfiguration.healthCheckInterval
            } else {
                baseConfiguration.healthCheckFailedInterval
            }
        jobManager.rescheduleJob(entity, javaClass, interval)

        return true
    }

    abstract fun healthCheck(
        entity: T,
        jobData: JobDataMap,
    ): HealthStatus
}
