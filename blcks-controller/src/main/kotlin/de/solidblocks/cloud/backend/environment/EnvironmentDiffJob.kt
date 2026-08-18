package de.solidblocks.cloud.backend.environment

import de.solidblocks.cloud.backend.jobs.BaseEntityStatusJob
import de.solidblocks.cloud.model.entities.EnvironmentId
import de.solidblocks.cloud.model.environments.EnvironmentEntity
import de.solidblocks.cloud.model.environments.EnvironmentStatus
import de.solidblocks.cloud.model.environments.EnvironmentsRepository
import de.solidblocks.cloud.model.status.ParentStatusReference
import org.quartz.JobDataMap
import org.springframework.context.ApplicationContext
import org.springframework.stereotype.Component
import java.util.UUID

/**
 * Status job for environments, reporting [EnvironmentStatus.ok] unconditionally.
 *
 * An environment owns no provisioned infrastructure of its own - its servers do - so there is
 * nothing to diff yet. Without a status job at all it would stay `unknown` forever, which reads
 * as "broken" in the console; this reports the environment itself as healthy until there is
 * something real to reconcile. Replace [entityStatus] with an actual diff once environments gain
 * reconcilable state.
 *
 * Runs on every status so it also recovers an entity from `error`.
 */
@Component
class EnvironmentDiffJob(
    applicationContext: ApplicationContext,
    repository: EnvironmentsRepository,
) : BaseEntityStatusJob<EnvironmentEntity, EnvironmentId, EnvironmentStatus>(
        applicationContext,
        repository,
        EnvironmentDiffJob::class,
        EnvironmentStatus.error,
    ) {
    override fun entityStatus(
        entity: EnvironmentEntity,
        jobData: JobDataMap,
    ) = EnvironmentStatus.ok

    override fun parentEntity(entity: EnvironmentEntity): ParentStatusReference<*>? = null

    override fun entityId(uuid: UUID) = EnvironmentId(uuid)
}
