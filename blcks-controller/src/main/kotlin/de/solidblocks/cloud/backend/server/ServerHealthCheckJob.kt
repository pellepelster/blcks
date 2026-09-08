package de.solidblocks.cloud.backend.server

import de.solidblocks.base.SolidblocksServersConfiguration
import de.solidblocks.base.entities.ServerId
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.controller.jobs.BaseHealthCheckJob
import de.solidblocks.cloud.model.servers.EnvironmentServerEntity
import de.solidblocks.cloud.model.servers.EnvironmentServersRepository
import de.solidblocks.cloud.model.status.ParentStatusReference
import de.solidblocks.cloud.model.status.asStatusParent
import de.solidblocks.ssh.HostVerification
import de.solidblocks.ssh.SSHClient
import de.solidblocks.ssh.SSHKeyUtils
import org.quartz.JobDataMap
import org.springframework.context.ApplicationContext
import org.springframework.stereotype.Component
import java.util.UUID

@Component
class ServerHealthCheckJob(
    applicationContext: ApplicationContext,
    repository: EnvironmentServersRepository,
    val serverService: ServerService,
    jobConfiguration: SolidblocksServersConfiguration,
) : BaseHealthCheckJob<EnvironmentServerEntity, ServerId>(
        applicationContext,
        repository,
        ServerHealthCheckJob::class,
        jobConfiguration,
    ) {
    /**
     * Stopped with the diff and apply when the delete is asked for; this is the backstop for a
     * stop that missed it, so what is being destroyed is not probed until the next restart.
     */
    override fun isDeletionRequested(entity: EnvironmentServerEntity) = entity.deletionRequested != null

    override fun healthCheck(
        entity: EnvironmentServerEntity,
        jobData: JobDataMap,
    ): HealthStatus {
        // nothing to check before the machine has an address, a login and a key
        val access = serverService.sshAccess(entity)
        if (access == null) {
            logger.info { "${entity.logText()} is not reachable over ssh yet, skipping healthcheck" }
            return HealthStatus.unknown
        }

        // The key is loaded inside the try as well: an unreadable key is a server that cannot be
        // reached, which is an unhealthy server and not a failed job.
        return try {
            SSHClient(
                access.host,
                SSHKeyUtils.loadKey(access.privateKey),
                HostVerification.Pinned(access.hostPublicKey),
                username = access.user,
            ).use {
                HealthStatus.healthy
            }
        } catch (e: Exception) {
            logger.info(e) { "${entity.logText()} is not reachable over ssh, reporting unhealthy" }
            HealthStatus.unhealthy
        }
    }

    override fun parentEntity(entity: EnvironmentServerEntity): ParentStatusReference<*> = entity.environment.asStatusParent()

    override fun entityId(uuid: UUID) = ServerId(uuid)
}
