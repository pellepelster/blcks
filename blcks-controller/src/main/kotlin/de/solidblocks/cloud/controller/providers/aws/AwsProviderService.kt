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

/**
 * Registers an AWS account as a provider and hands out what a provisioning run of it needs. The
 * account credential it stores is the one the controller creates buckets and IAM users with; the
 * credentials a tenant's own workload uses are the ones an apply puts on the environment, and
 * never these.
 */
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
    ): ProviderEntity {
        val provider = providerService.create(name, PROVIDER_TYPE, permissions)
        secretService.create(SecretType.SharedAwsAccessKeyId, provider.id, accessKeyId)
        secretService.create(SecretType.SharedAwsSecretAccessKey, provider.id, secretAccessKey)
        return provider
    }

    /**
     * The one AWS account this installation provisions into, or null when none is registered -
     * an environment then simply provisions no bucket. More than one is refused rather than
     * picked between: both would want the same bucket names in different accounts.
     */
    fun provider(): ProviderEntity? {
        val providers = providerService.list(adminPermissions()).filter { it.type == PROVIDER_TYPE }

        if (providers.size > 1) {
            throw IllegalStateException(
                "more than one '$PROVIDER_TYPE' provider registered: ${providers.joinToString(", ") { it.logText() }}",
            )
        }

        return providers.singleOrNull()
    }

    /**
     * Where the access key of the IAM user an [environment]'s apply creates is kept. Rotated
     * rather than created: the first write has no active generation to retire, and a re-created
     * user brings a new key that has to replace the one before it - a create would collide.
     */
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
