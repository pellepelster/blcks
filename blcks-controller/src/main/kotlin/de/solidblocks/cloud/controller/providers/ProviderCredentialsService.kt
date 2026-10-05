package de.solidblocks.cloud.controller.providers

import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.ServerId
import de.solidblocks.cloud.backend.server.ServerService
import de.solidblocks.cloud.controller.providers.aws.AwsProviderService
import de.solidblocks.cloud.controller.providers.aws.SolidblocksAwsConfiguration
import de.solidblocks.cloud.controller.providers.hetzner.HetznerCloudProviderService
import de.solidblocks.cloud.controller.provisioner.ProviderCredentials
import de.solidblocks.cloud.model.deployments.DeploymentEntity
import de.solidblocks.cloud.model.providers.ProviderEntity
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.core.secret.SecretService
import org.springframework.stereotype.Service

@Service
class ProviderCredentialsService(
    private val serverService: ServerService,
    private val secretService: SecretService,
    private val awsProviderService: AwsProviderService,
    private val awsConfiguration: SolidblocksAwsConfiguration,
) {
    fun forDeployment(deployment: DeploymentEntity): List<ProviderCredentials> =
        deployment.server?.let { server ->
            forServer(server.id) + listOfNotNull(awsProviderService.provider()?.let { forProvider(it) })
        } ?: emptyList()

    fun forServer(id: ServerId): List<ProviderCredentials> {
        val view =
            serverService.get(id, adminPermissions())
                ?: throw IllegalStateException("unknown server ${id.uuid}")

        return listOfNotNull(forProvider(view.serverType.provider))
    }

    fun forEnvironment(id: EnvironmentId): List<ProviderCredentials> {
        val serverProviders =
            serverService
                .list(id, adminPermissions())
                .map { it.serverType.provider }
                .distinctBy { it.id }

        return (serverProviders + listOfNotNull(awsProviderService.provider()))
            .distinctBy { it.id }
            .mapNotNull { forProvider(it) }
    }

    fun forProvider(provider: ProviderEntity): ProviderCredentials? =
        when (provider.type) {
            HetznerCloudProviderService.PROVIDER_TYPE -> {
                val token =
                    secretService.get(SecretType.SharedHetznerApiKey, provider.id)
                        ?: throw IllegalStateException("provider '${provider.name.name}' has no api token stored")
                ProviderCredentials.HetznerCloud(token)
            }

            AwsProviderService.PROVIDER_TYPE -> {
                val accessKeyId =
                    secretService.get(SecretType.SharedAwsAccessKeyId, provider.id)
                        ?: throw IllegalStateException("provider '${provider.name.name}' has no access key id stored")
                val secretAccessKey =
                    secretService.get(SecretType.SharedAwsSecretAccessKey, provider.id)
                        ?: throw IllegalStateException("provider '${provider.name.name}' has no secret access key stored")
                ProviderCredentials.Aws(accessKeyId, secretAccessKey, awsConfiguration.region)
            }

            else -> null
        }
}
