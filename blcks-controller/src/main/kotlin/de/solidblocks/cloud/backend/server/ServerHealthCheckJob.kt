package de.solidblocks.cloud.backend.server

import de.solidblocks.base.entities.ServerId
import de.solidblocks.base.entities.logText
import de.solidblocks.cloud.api.health.HealthStatus
import de.solidblocks.cloud.controller.jobs.BaseHealthCheckJob
import de.solidblocks.cloud.controller.providers.ServerResourcesFactoryRegistry
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.cloud.model.servers.EnvironmentServerEntity
import de.solidblocks.cloud.model.servers.EnvironmentServersRepository
import de.solidblocks.cloud.model.status.ParentStatusReference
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
    val serverService: ServerService,
    val serverResourcesFactoryRegistry: ServerResourcesFactoryRegistry,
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

        // A deployment-created server carries its own key pair; older environment-scoped servers
        // only have the environment's. Whichever opens the machine is the one that was installed.
        val sshPrivateKey =
            secretService.get(SecretType.ServerSshPrivateKey, entity.id)
                ?: secretService.get(SecretType.EnvironmentSshPrivateKey, entity.environment.id)

        if (sshPrivateKey == null) {
            logger.error { " private key not found for ${entity.logText()}, skipping healthcheck" }
            return HealthStatus.unknown
        }

        // the login is the provider's business: root on hetzner images, debian on the libvirt ones
        val user =
            serverService
                .get(entity.id, adminPermissions())
                ?.serverType
                ?.provider
                ?.let { serverResourcesFactoryRegistry.byType(it.type)?.sshUser }

        if (user == null) {
            logger.error { "no ssh user known for ${entity.logText()}'s provider, skipping healthcheck" }
            return HealthStatus.unknown
        }

        val sshKeyPair = SSHKeyUtils.loadKey(sshPrivateKey)

        return try {
            SSHClient(entity.ipAddressV4!!, sshKeyPair, null, username = user).use {
                HealthStatus.healthy
            }
        } catch (e: Exception) {
            HealthStatus.unhealthy
        }
    }

    override fun parentEntity(entity: EnvironmentServerEntity): ParentStatusReference<*>? = null

    override fun entityId(uuid: UUID) = ServerId(uuid)
}
