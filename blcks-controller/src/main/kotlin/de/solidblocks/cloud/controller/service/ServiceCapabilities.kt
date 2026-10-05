package de.solidblocks.cloud.controller.service

data class ServiceCapabilities(
    val requiresServer: Boolean,
    val supportsTakeout: Boolean,
    val supportsHealthCheck: Boolean,
    val supportsSecretRotation: Boolean,
) {
    companion object {
        val UNKNOWN_TYPE =
            ServiceCapabilities(
                requiresServer = false,
                supportsTakeout = false,
                supportsHealthCheck = false,
                supportsSecretRotation = false,
            )
    }
}
