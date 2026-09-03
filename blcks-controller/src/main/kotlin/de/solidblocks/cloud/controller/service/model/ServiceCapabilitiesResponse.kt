package de.solidblocks.cloud.controller.service.model

import de.solidblocks.cloud.controller.service.ServiceCapabilities

/**
 * What the type of a service can do. Carried on every response that stands for a service - the
 * generic one, a deployment's service, and each type's own - because the view that acts on a
 * capability already holds one of them, and asking for a catalog of types would be a second
 * request for a handful of booleans.
 */
data class ServiceCapabilitiesResponse(
    /**
     * Whether deploying this service needs a server. False for a type that runs on shared
     * infrastructure, and a deploy of it takes no server type at all.
     */
    val requiresServer: Boolean,
    /** Whether this type can export what it holds, which is what decides if there is an export tab. */
    val supportsTakeout: Boolean,
    /**
     * Whether this type can say if what it deployed answers. False means its deployments carry no
     * health at all, which the console shows as "not checked" rather than as unknown.
     */
    val supportsHealthCheck: Boolean,
    /**
     * Whether this type keeps secrets of its own that a tenant may rotate, which is what decides
     * if the view offers the action.
     */
    val supportsSecretRotation: Boolean,
)

fun ServiceCapabilities.toResponse() =
    ServiceCapabilitiesResponse(
        requiresServer = requiresServer,
        supportsTakeout = supportsTakeout,
        supportsHealthCheck = supportsHealthCheck,
        supportsSecretRotation = supportsSecretRotation,
    )
