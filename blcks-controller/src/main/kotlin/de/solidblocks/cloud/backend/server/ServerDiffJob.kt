package de.solidblocks.cloud.backend.server

import de.solidblocks.base.entities.ServerId
import de.solidblocks.cloud.controller.jobs.BaseEntityStatusJob
import de.solidblocks.cloud.model.servers.EnvironmentServerEntity
import de.solidblocks.cloud.model.servers.EnvironmentServersRepository
import de.solidblocks.cloud.model.servers.ServerStatus
import de.solidblocks.cloud.model.status.ParentStatusReference
import org.quartz.JobDataMap
import org.springframework.context.ApplicationContext
import org.springframework.stereotype.Component
import java.util.UUID

/**
 * Status job for servers, reporting [ServerStatus.ok] unconditionally.
 *
 * A server provisions nothing of its own: the machine, its size and the roles applied to it belong
 * to the deployment that runs on it, and that deployment's own jobs reconcile them. Without a
 * status job at all a server would stay `unknown` forever, which reads as "broken" in the console;
 * this reports the row itself as healthy. Whether the machine is actually up is a separate
 * question, and the one [ServerHealthCheckJob] answers.
 *
 * Runs on every status so it also recovers a server from `error`.
 */
@Component
class ServerDiffJob(
    applicationContext: ApplicationContext,
    repository: EnvironmentServersRepository,
) : BaseEntityStatusJob<EnvironmentServerEntity, ServerId, ServerStatus>(
        applicationContext,
        repository,
        ServerDiffJob::class,
        ServerStatus.error,
    ) {
    override fun entityStatus(
        entity: EnvironmentServerEntity,
        jobData: JobDataMap,
    ) = ServerStatus.ok

    override fun parentEntity(entity: EnvironmentServerEntity): ParentStatusReference<*>? = null

    override fun entityId(uuid: UUID) = ServerId(uuid)
}
