package de.solidblocks.cloud.controller.providers.aws

import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.cloud.backend.provider.ProviderService
import de.solidblocks.cloud.model.providers.ProviderEntity
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.resources.ResourcePermissions.Companion.adminPermissions
import de.solidblocks.cloud.model.secrets.SecretType
import de.solidblocks.core.secret.SecretService
import de.solidblocks.provisioner.aws.iam.AwsAccessKeySink
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.stereotype.Service

@Service
class AwsProviderService(
    private val providerService: ProviderService,
    private val secretService: SecretService,
) {
    private val logger = KotlinLogging.logger {}

    fun create(
        name: String,
        accessKeyId: String,
        secretAccessKey: String,
        permissions: ResourcePermissions,
        description: String? = null,
    ): ProviderEntity {
        val provider = providerService.create(name, PROVIDER_TYPE, permissions, description)
        secretService.create(SecretType.SharedAwsAccessKeyId, provider.id, accessKeyId)
        secretService.create(SecretType.SharedAwsSecretAccessKey, provider.id, secretAccessKey)
        return provider
    }

    fun provider(): ProviderEntity? {
        val providers = providerService.list(adminPermissions()).filter { it.type == PROVIDER_TYPE }

        if (providers.size > 1) {
            throw IllegalStateException(
                "more than one '$PROVIDER_TYPE' provider registered: ${providers.joinToString(", ") { it.logText() }}",
            )
        }

        return providers.singleOrNull()
    }

    fun accessKeySink(environment: EnvironmentId) =
        AwsAccessKeySink { userName, accessKeyId, secretAccessKey ->
            logger.info { "storing access key of IAM user '$userName' for environment ${environment.uuid}" }
            secretService.rotate(SecretType.EnvironmentAwsAccessKeyId, environment, accessKeyId)
            secretService.rotate(SecretType.EnvironmentAwsSecretAccessKey, environment, secretAccessKey)
        }

    companion object {
        const val PROVIDER_TYPE = "aws"
    }
}
