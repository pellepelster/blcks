package de.solidblocks.cloud.backend.environment.model

/**
 * What the console sends to add an environment. The name is all a tenant chooses; the controller
 * creates the keys, certificate authorities, bucket and jobs. There is no default flag: the
 * environment the tenant was registered with stays the default.
 */
data class CreateEnvironmentRequest(
    val name: String,
)
