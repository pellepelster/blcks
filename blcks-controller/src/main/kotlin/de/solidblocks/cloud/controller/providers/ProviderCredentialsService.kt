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
 * Resolves the [ProviderCredentials] a provisioning run of an entity needs, walking from the
 * entity to its provider and from the provider to its stored secret. Runs with admin permissions:
 * a provider's credential is shared infrastructure, deliberately not visible through any tenant's
 * own permissions.
 */
@Service
class ProviderCredentialsService(
    private val serverService: ServerService,
    private val secretService: SecretService,
    private val awsProviderService: AwsProviderService,
    private val awsConfiguration: SolidblocksAwsConfiguration,
) {
    /**
     * The credentials for the provider of the deployment's target server, together with the AWS
     * account. A serverless deployment provisions nothing that needs credentials, so it resolves
     * to none; a provider whose type needs no credential (libvirt) does the same.
     *
     * The account rides along whatever the machine runs on: a deployment resolves the bucket of
     * its environment - a `postgresql-standalone` instance backs up to it - and a lookup only
     * resolves while the run holds the credentials of the account that owns it.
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
     * The credentials for the providers of the environment's servers - an environment has no
     * provider of its own, its network lives wherever its servers do - together with the AWS
     * account, which an environment provisions into whether or not it has a server: its bucket
     * belongs to the environment, not to a machine.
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
