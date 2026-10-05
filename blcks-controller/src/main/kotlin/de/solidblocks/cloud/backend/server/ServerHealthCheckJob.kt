package de.solidblocks.cloud.backend.server

import de.solidblocks.base.SolidblocksServersConfiguration
import de.solidblocks.base.entities.ServerId
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.backend.server.maintenance.ServerMaintenanceStateStore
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
    private val maintenanceStateStore: ServerMaintenanceStateStore,
) : BaseHealthCheckJob<EnvironmentServerEntity, ServerId>(
        applicationContext,
        repository,
        ServerHealthCheckJob::class,
        jobConfiguration,
    ) {
    override fun skipReason(entity: EnvironmentServerEntity): String? =
        if (maintenanceStateStore.isRestarting(entity.id)) "the server is restarted in its maintenance window" else null

    override fun healthCheck(
        entity: EnvironmentServerEntity,
        jobData: JobDataMap,
    ): HealthStatus {
        val access = serverService.sshAccess(entity)
        if (access == null) {
            logger.info { "${entity.logText()} is not reachable over ssh yet, skipping healthcheck" }
            return HealthStatus.unknown
        }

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
