package de.solidblocks.cloud.controller.provisioner

/**
 * Credentials for the providers a provisioning run touches. Sealed so a job resolving credentials
 * for a provider type the [ProvisionerFactory] does not understand is a compile error rather than
 * a run that silently provisions nothing.
 */
sealed interface ProviderCredentials {
    data class HetznerCloud(
        val apiToken: String,
    ) : ProviderCredentials

    /**
     * The account credential buckets and IAM users are created with, and the region they are
     * created in - the region is configuration of the installation rather than of the account,
     * and is resolved where the credentials are.
     */
    data class Aws(
        val accessKeyId: String,
        val secretAccessKey: String,
        val region: String,
    ) : ProviderCredentials
}
