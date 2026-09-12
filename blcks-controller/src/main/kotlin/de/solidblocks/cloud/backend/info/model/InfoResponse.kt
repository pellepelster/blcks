package de.solidblocks.cloud.backend.info.model

/**
 * What an unauthenticated caller may know about this installation.
 *
 * @property rootDomain the domain every generated address lives under, for example the
 *   `<tenant>.<root-domain>` a service answers on without a custom domain. The registration page
 *   shows it, so it must be readable before anyone has an account.
 * @property version the revision this controller was built from, the short commit hash of the build
 *   (see `ControllerVersion`). `dev` means a build that was stamped with no revision, which every
 *   locally started controller is.
 */
data class InfoResponse(
    val rootDomain: String,
    val version: String,
)
