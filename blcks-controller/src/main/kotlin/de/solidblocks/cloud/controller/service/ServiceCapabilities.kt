package de.solidblocks.cloud.controller.service

/**
 * What a service type can do, as its [ServiceManager] declares it. The same answer for every service
 * of a type, so it is read from the manager rather than from a list of type names that would go
 * stale.
 *
 * Carried to the console on the service and on a deployment's service (see
 * `ServiceCapabilitiesResponse`), where the views that act on it are.
 */
data class ServiceCapabilities(
    /**
     * Whether a deployment of this type runs on a server of its own. A type on shared
     * infrastructure, such as `pages`, answers false and its deployment gets no server.
     */
    val requiresServer: Boolean,
    /** Whether this type can export what it holds, which is what decides if there is an export tab. */
    val supportsTakeout: Boolean,
    /**
     * Whether this type can say if what it deployed answers. A type that cannot has no health check
     * job, so the console says "not checked" rather than an `unknown` that reads as a fault.
     */
    val supportsHealthCheck: Boolean,
    /**
     * Whether this type keeps secrets a tenant may rotate, which is what decides if the console
     * offers the action at all.
     */
    val supportsSecretRotation: Boolean,
) {
    companion object {
        /**
         * What a type this controller has no manager for can do, which is nothing: it deploys
         * nothing that needs a machine, and there is nobody to ask for an export or a rotation.
         */
        val UNKNOWN_TYPE =
            ServiceCapabilities(
                requiresServer = false,
                supportsTakeout = false,
                supportsHealthCheck = false,
                supportsSecretRotation = false,
            )
    }
}
