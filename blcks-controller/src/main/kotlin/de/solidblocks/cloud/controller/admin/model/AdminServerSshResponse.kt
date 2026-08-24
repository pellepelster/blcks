package de.solidblocks.cloud.controller.admin.model

/**
 * What the admin cli needs to open a shell on a server. [host], [user] and [privateKey] are
 * null together while the machine cannot be reached yet - no address, or no key installed.
 */
data class AdminServerSshResponse(
    val name: String,
    val host: String?,
    val user: String?,
    val privateKey: String?,
)
