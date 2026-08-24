package de.solidblocks.cloud.controller.providers

import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.ServerId
import de.solidblocks.cloud.backend.server.ServerService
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
) {
    /**
     * The credentials for the provider of the deployment's target server. A serverless deployment
     * provisions nothing that needs credentials, so it resolves to none; a provider whose type
     * needs no credential (libvirt) does the same.
     */
    fun forDeployment(deployment: DeploymentEntity): List<ProviderCredentials> = deployment.server?.let { forServer(it.id) } ?: emptyList()

    /** The credentials for the provider of the server's type; none when the provider needs none. */
    fun forServer(id: ServerId): List<ProviderCredentials> {
        val view =
            serverService.get(id, adminPermissions())
                ?: throw IllegalStateException("unknown server ${id.uuid}")

        return listOfNotNull(forProvider(view.serverType.provider))
    }

    /**
     * The credentials for the providers of the environment's servers - an environment has no
     * provider of its own, its network lives wherever its servers do. None without servers.
     */
    fun forEnvironment(id: EnvironmentId): List<ProviderCredentials> =
        serverService
            .list(id, adminPermissions())
            .map { it.serverType.provider }
            .distinctBy { it.id }
            .mapNotNull { forProvider(it) }

    fun forProvider(provider: ProviderEntity): ProviderCredentials? =
        when (provider.type) {
            HetznerCloudProviderService.PROVIDER_TYPE -> {
                val token =
                    secretService.get(SecretType.SharedHetznerApiKey, provider.id)
                        ?: throw IllegalStateException("provider '${provider.name.name}' has no api token stored")
                ProviderCredentials.HetznerCloud(token)
            }

            else -> null
        }
}
