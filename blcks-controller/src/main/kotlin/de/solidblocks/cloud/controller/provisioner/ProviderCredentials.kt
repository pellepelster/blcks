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
}
