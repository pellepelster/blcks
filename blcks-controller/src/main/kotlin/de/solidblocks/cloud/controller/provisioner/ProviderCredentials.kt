package de.solidblocks.cloud.controller.provisioner

sealed interface ProviderCredentials {
    data class HetznerCloud(
        val apiToken: String,
    ) : ProviderCredentials

    data class Aws(
        val accessKeyId: String,
        val secretAccessKey: String,
        val region: String,
    ) : ProviderCredentials
}
