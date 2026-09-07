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

/**
 * Resolves the [ProviderCredentials] a provisioning run of an entity needs, from the entity to its
 * provider and from the provider to its stored secret. Runs with admin permissions, because a
 * provider's secret is shared infrastructure and no tenant's permissions reach it.
 */
@Service
class ProviderCredentialsService(
    private val serverService: ServerService,
    private val secretService: SecretService,
    private val awsProviderService: AwsProviderService,
    private val awsConfiguration: SolidblocksAwsConfiguration,
) {
    /**
     * The secrets for the provider of the deployment's target server, with the AWS account. A
     * deployment without a server resolves to none, and so does a provider type that needs no
     * secret, such as libvirt.
     *
     * The account rides along whatever the server runs on, because a deployment resolves its
     * environment's bucket and a lookup resolves only while the run holds the account's secrets.
     */
    fun forDeployment(deployment: DeploymentEntity): List<ProviderCredentials> =
        deployment.server?.let { server ->
            forServer(server.id) + listOfNotNull(awsProviderService.provider()?.let { forProvider(it) })
        } ?: emptyList()

    /** The credentials for the provider of the server's type; none when the provider needs none. */
    fun forServer(id: ServerId): List<ProviderCredentials> {
        val view =
            serverService.get(id, adminPermissions())
                ?: throw IllegalStateException("unknown server ${id.uuid}")

        return listOfNotNull(forProvider(view.serverType.provider))
    }

    /**
     * The secrets for the providers of the environment's servers, because an environment has no
     * provider of its own, together with the AWS account, which it provisions into whether or not
     * it has a server: the bucket belongs to the environment.
     */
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
