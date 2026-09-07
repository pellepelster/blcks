package de.solidblocks.cloud.backend.info.model

/**
 * What an unauthenticated caller may know about this installation.
 *
 * @property rootDomain the domain every generated address lives under, for example the
 *   `<tenant>.<root-domain>` a service answers on without a custom domain. The registration page
 *   shows it, so it must be readable before anyone has an account.
 */
data class InfoResponse(
    val rootDomain: String,
)
