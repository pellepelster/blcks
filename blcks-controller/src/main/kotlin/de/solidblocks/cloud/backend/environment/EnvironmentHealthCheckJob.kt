package de.solidblocks.cloud.backend.environment

import de.solidblocks.base.SolidblocksEnvironmentsConfiguration
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.controller.jobs.BaseHealthCheckJob
import de.solidblocks.cloud.model.environments.EnvironmentEntity
import de.solidblocks.cloud.model.environments.EnvironmentsRepository
import de.solidblocks.cloud.model.status.ParentStatusReference
import de.solidblocks.cloud.model.status.asStatusParent
import org.quartz.JobDataMap
import org.springframework.context.ApplicationContext
import org.springframework.stereotype.Component
import java.util.UUID

/**
 * Health check for environments, reporting healthy unconditionally - an environment has no
 * endpoint of its own to probe; its servers are checked individually. It exists so the console
 * shows a health, rather than the `unknown` an entity without any health row keeps forever.
 * See [EnvironmentDiffJob] for the same reasoning on status.
 */
@Component
class EnvironmentHealthCheckJob(
    applicationContext: ApplicationContext,
    repository: EnvironmentsRepository,
    jobConfiguration: SolidblocksEnvironmentsConfiguration,
) : BaseHealthCheckJob<EnvironmentEntity, EnvironmentId>(
        applicationContext,
        repository,
        EnvironmentHealthCheckJob::class,
        jobConfiguration,
    ) {
    override fun healthCheck(
        entity: EnvironmentEntity,
        jobData: JobDataMap,
    ): HealthStatus = HealthStatus.healthy

    override fun parentEntity(entity: EnvironmentEntity): ParentStatusReference<*> = entity.tenant.asStatusParent()

    override fun entityId(uuid: UUID) = EnvironmentId(uuid)
}
