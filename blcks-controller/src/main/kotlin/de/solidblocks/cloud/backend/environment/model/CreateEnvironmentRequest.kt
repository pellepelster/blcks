package de.solidblocks.cloud.backend.environment.model

/**
 * What the console sends to add an environment. The name is all a tenant chooses; everything else
 * an environment carries - its keys, its certificate authorities, its bucket, its jobs - the
 * controller creates with it.
 *
 * The default flag is not part of this: the environment the tenant is registered with is the
 * default one, and it stays the default.
 */
data class CreateEnvironmentRequest(
    val name: String,
)
