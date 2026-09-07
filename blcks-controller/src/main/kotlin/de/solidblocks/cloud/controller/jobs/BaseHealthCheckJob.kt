package de.solidblocks.cloud.controller.jobs

import de.solidblocks.base.JobConfiguration
import de.solidblocks.base.entities.Entity
import de.solidblocks.base.entities.EntityId
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.backend.health.EntityHealthService
import de.solidblocks.cloud.model.Repository
import de.solidblocks.cloud.model.references.NamedResourceEntityReference
import org.quartz.JobDataMap
import org.springframework.context.ApplicationContext
import kotlin.reflect.KClass

abstract class BaseHealthCheckJob<T : Entity<ID>, ID : EntityId>(
    applicationContext: ApplicationContext,
    repository: Repository<T, ID>,
    loggerName: KClass<*>,
    private val jobConfiguration: JobConfiguration,
) : BaseEntityJob<T, ID>(applicationContext, repository, loggerName) {
    protected val entityHealthService = applicationContext.getBean(EntityHealthService::class.java)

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
                jobConfiguration.healthCheckInterval
            } else {
                jobConfiguration.healthCheckFailedInterval
            }
        jobManager.rescheduleJob(entity, javaClass, interval)

        return true
    }

    /**
     * A health check waits for the parent's first healthy result rather than its current one: while
     * the parent is first provisioned the entity cannot answer, and a check then would record an
     * unhealthy that says nothing. After that first result the check keeps running, so a later
     * parent outage still shows.
     */
    override fun parentHealthAllowsRun(
        entity: T,
        parent: NamedResourceEntityReference<*, *, *>,
    ): Boolean {
        if (entityHealthService.wasEverHealthy(parent.id)) {
            return true
        }

        logger.info { "parent ${parent.logText()} of ${entity.logText()} was never healthy, skipping health check" }
        return false
    }

    abstract fun healthCheck(
        entity: T,
        jobData: JobDataMap,
    ): HealthStatus
}
