package de.solidblocks.cloud.backend.server

import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.backend.jobs.BaseHealthCheckJob
import de.solidblocks.cloud.model.entities.ServerId
import de.solidblocks.cloud.model.entities.logText
import de.solidblocks.cloud.model.environments.EnvironmentsRepository
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.cloud.model.servers.BaseServerEntity
import de.solidblocks.cloud.model.servers.EnvironmentServerEntity
import de.solidblocks.cloud.model.servers.EnvironmentServersRepository
import de.solidblocks.cloud.model.servers.ServersRepository
import de.solidblocks.core.secret.SecretService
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
    val secretService: SecretService,
) : BaseHealthCheckJob<EnvironmentServerEntity, ServerId>(
    applicationContext,
    repository,
    ServerHealthCheckJob::class,
) {
    override fun healthCheck(
        entity: EnvironmentServerEntity,
        jobData: JobDataMap,
    ): HealthStatus {

        if (entity.ipAddressV4 == null) {
            logger.info { "${entity.logText()} has not ip address, skipping healthcheck" }
            return HealthStatus.unknown
        }

        val sshPrivateKey = secretService.get(
            SecretType.EnvironmentSshPrivateKey,
            entity.environment.id,
        )

        if (sshPrivateKey == null) {
            logger.error { " private key not found for ${entity.logText()}, skipping healthcheck" }
            return HealthStatus.unknown
        }

        val sshKeyPair = SSHKeyUtils.loadKey(sshPrivateKey)

        return try {
            SSHClient(entity.ipAddressV4!!, sshKeyPair, null, username = "debian")
            HealthStatus.healthy
        } catch (e: Exception) {
            HealthStatus.unhealthy
        }
    }

    override fun parentEntity(entity: EnvironmentServerEntity) = null

    override fun onHealthy(entity: EnvironmentServerEntity) {
        logger.info { "${entity.logText()} changed to healthy, triggering downstream jobs" }
        /*
        entity.environments.forEach {
            applicationContext.getBean(EnvironmentService::class.java).get(it.id, adminPermissions())?.let {
                jobManager.scheduleOneShot(it, EnvironmentDiffJob::class.java)
            }
        }
        entity.resourceGroups.forEach {
            applicationContext.getBean(EnvironmentService::class.java).get(it.id, adminPermissions())?.let {
                jobManager.scheduleOneShot(it, ResourceGroupDiffJob::class.java)
            }
        }*/
    }

    override fun entityId(uuid: UUID) = ServerId(uuid)
}
