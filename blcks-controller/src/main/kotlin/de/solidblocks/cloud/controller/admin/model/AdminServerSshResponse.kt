package de.solidblocks.cloud.controller.admin.model

/**
 * What the admin cli needs to open a shell on a server. [host], [user], [privateKey] and
 * [hostPublicKey] are null together while the machine cannot be reached yet - no address, or no
 * key installed.
 *
 * [hostPublicKey] is the identity the machine has to answer with, so the shell the cli opens
 * pins it rather than trusting whatever is at that address.
 */
data class AdminServerSshResponse(
    val name: String,
    val host: String?,
    val user: String?,
    val privateKey: String?,
    val hostPublicKey: String?,
)
